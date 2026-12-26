import javax.swing.*;
import java.awt.*;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class WBSEDCLBillGenerator {
    public static void main(String[] args) {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (ClassNotFoundException | InstantiationException
                 | IllegalAccessException | UnsupportedLookAndFeelException ex) {
            JOptionPane.showMessageDialog(null,
                    "Unable to set the system Look and Feel: " + ex.getMessage(),
                    "Look and Feel Error", JOptionPane.ERROR_MESSAGE);
        }

        SwingUtilities.invokeLater(() -> {
            Model model = new Model();
            View view = new View();
            new Controller(model, view);
            view.setVisible(true);
        });
    }

    /*
     * MODEL
     * Owns bill data and calculations. It has no Swing components and does not
     * know about buttons, text fields, or dialogs.
     */
    public static class Model {
        private static final DateTimeFormatter INPUT_DATE_FORMAT =
                DateTimeFormatter.ofPattern("dd/MM/uuuu")
                        .withResolverStyle(ResolverStyle.STRICT);
        private static final DateTimeFormatter BILL_DATE_FORMAT =
                DateTimeFormatter.ofPattern("dd/MM/yyyy");
        private static final BigDecimal MVCA_PER_UNIT = new BigDecimal("0.25");
        private static final BigDecimal FIXED_CHARGE_PER_KVA_MONTH =
                new BigDecimal("15.00");
        private static final BigDecimal ONE_PERCENT = new BigDecimal("0.01");
        private static final BigDecimal TEN_PERCENT = new BigDecimal("0.10");
        private static final BigDecimal ZERO = BigDecimal.ZERO;

        public BillInput validateAndCreateInput(BillInputData data) {
            String consumerId = requiredText(data.consumerId, "Consumer ID");
            String consumerName = requiredText(data.consumerName, "Consumer Name");
            String address = requiredText(data.address, "Address / CCC Office");
            String meterNumber = requiredText(data.meterNumber, "Meter Number");

            BigDecimal load = parseDecimal(data.sanctionedLoad,
                    "Sanctioned Load", true);
            long previousReading = parseReading(data.previousReading,
                    "Previous Reading");
            long currentReading = parseReading(data.currentReading,
                    "Current Reading");
            BigDecimal meterRent = parseDecimal(data.meterRent,
                    "Meter Rent", false).setScale(2, RoundingMode.HALF_UP);
            BigDecimal arrears = parseDecimal(data.arrears,
                    "Previous Arrears", false).setScale(2, RoundingMode.HALF_UP);

            if (currentReading < previousReading) {
                throw new IllegalArgumentException(
                        "Current Reading must be greater than or equal to Previous Reading.");
            }

            LocalDate billDate;
            try {
                billDate = LocalDate.parse(data.billDate, INPUT_DATE_FORMAT);
            } catch (DateTimeParseException ex) {
                throw new IllegalArgumentException(
                        "Bill Date must be a valid date in DD/MM/YYYY format.");
            }

            return new BillInput(consumerId, consumerName, address, meterNumber,
                    data.billingCycle, data.category, load, previousReading,
                    currentReading, meterRent, arrears, billDate);
        }

        public BillCalculation calculate(BillInput input) {
            long units = input.currentReading - input.previousReading;
            int months = "Quarterly (3 Months)".equals(input.billingCycle) ? 3 : 1;
            List<SlabCharge> slabs =
                    calculateEnergyCharge(units, months, input.category);

            BigDecimal energyCharge = ZERO;
            for (SlabCharge slab : slabs) {
                energyCharge = energyCharge.add(slab.amount);
            }

            BigDecimal fixedCharge = input.sanctionedLoad
                    .multiply(FIXED_CHARGE_PER_KVA_MONTH)
                    .multiply(BigDecimal.valueOf(months))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal mvca = MVCA_PER_UNIT.multiply(BigDecimal.valueOf(units))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal duty = units > 300
                    ? energyCharge.multiply(TEN_PERCENT)
                            .setScale(2, RoundingMode.HALF_UP)
                    : ZERO.setScale(2, RoundingMode.HALF_UP);
            BigDecimal gross = energyCharge.add(fixedCharge).add(mvca)
                    .add(duty).add(input.meterRent)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal rebate = energyCharge.multiply(ONE_PERCENT)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal netPayable = gross.subtract(rebate).add(input.arrears)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal afterDueDate = gross.add(input.arrears)
                    .setScale(2, RoundingMode.HALF_UP);

            return new BillCalculation(
                    units, slabs, energyCharge, fixedCharge, mvca, duty, gross,
                    rebate, netPayable, afterDueDate,
                    input.billDate.plusDays(15), createBillNumber());
        }

        public String formatReceipt(BillInput input, BillCalculation bill) {
            StringBuilder text = new StringBuilder();
            text.append("WEST BENGAL STATE ELECTRICITY DISTRIBUTION COMPANY LIMITED (WBSEDCL)\n");
            text.append("                         ELECTRICITY BILL\n");
            text.append(repeat('-', 76)).append('\n');
            appendInfo(text, "Bill Number", bill.billNumber);
            appendInfo(text, "Bill Date", input.billDate.format(BILL_DATE_FORMAT));
            appendInfo(text, "Due Date", bill.dueDate.format(BILL_DATE_FORMAT));
            appendInfo(text, "Consumer ID", input.consumerId);
            appendInfo(text, "Consumer Name", input.consumerName);
            appendInfo(text, "Address / CCC", input.address);
            appendInfo(text, "Meter No", input.meterNumber);
            appendInfo(text, "Category", input.category);
            appendInfo(text, "Sanctioned Load",
                    input.sanctionedLoad.stripTrailingZeros().toPlainString() + " kVA");
            appendInfo(text, "Billing Cycle", input.billingCycle);
            text.append(repeat('-', 76)).append('\n');
            text.append("METER READING SUMMARY\n");
            appendInfo(text, "Previous Reading", input.previousReading + " kWh");
            appendInfo(text, "Current Reading", input.currentReading + " kWh");
            appendInfo(text, "Total Units Consumed", bill.units + " kWh");
            text.append(repeat('-', 76)).append('\n');
            text.append("ITEMIZED CHARGE BREAKDOWN\n");
            text.append(String.format(Locale.US, "%-58s %12s%n",
                    "Energy Charge (slab-wise)", "Amount"));

            if (bill.slabCharges.isEmpty()) {
                text.append(String.format(Locale.US, "  %-56s %12s%n",
                        "No units consumed", money(ZERO)));
            } else {
                for (SlabCharge slab : bill.slabCharges) {
                    String label = String.format(Locale.US,
                            "  %-28s %6d units @ %s",
                            slab.range, slab.units, money(slab.rate));
                    text.append(String.format(Locale.US, "%-58s %12s%n",
                            label, money(slab.amount)));
                }
            }

            appendAmount(text, "Energy Charge Total", bill.energyCharge);
            appendAmount(text, "Fixed / Demand Charge", bill.fixedCharge);
            appendAmount(text, "MVCA / Fuel Adjustment", bill.mvca);
            appendAmount(text, "Electricity Duty", bill.electricityDuty);
            appendAmount(text, "Meter Rent", input.meterRent);
            text.append(repeat('-', 76)).append('\n');
            appendAmount(text, "Gross Bill Amount", bill.gross);
            appendAmount(text, "Less: Timely Payment Rebate", bill.rebate.negate());
            appendAmount(text, "Add: Previous Arrears", input.arrears);
            text.append(repeat('=', 76)).append('\n');
            appendAmount(text, "NET PAYABLE AMOUNT", bill.netPayable);
            appendAmount(text,
                    "Amount if paid after Due Date (rebate not applied)",
                    bill.afterDueDate);
            text.append(repeat('=', 76)).append('\n');
            text.append("Rates are illustrative examples; verify the applicable WBSEDCL tariff.\n");
            text.append("No additional late-payment surcharge is included in this estimate.\n");
            return text.toString();
        }

        private List<SlabCharge> calculateEnergyCharge(
                long units, int months, String category) {
            long[] monthlyLimits = {34, 60, 100, 200};
            BigDecimal[] domesticRates = {
                    new BigDecimal("5.04"), new BigDecimal("6.33"),
                    new BigDecimal("7.12"), new BigDecimal("7.52"),
                    new BigDecimal("8.99")
            };
            BigDecimal[] commercialRates = {
                    new BigDecimal("6.50"), new BigDecimal("7.50"),
                    new BigDecimal("8.50"), new BigDecimal("9.50"),
                    new BigDecimal("10.50")
            };
            BigDecimal[] rates =
                    "Commercial".equals(category) ? commercialRates : domesticRates;

            List<SlabCharge> charges = new ArrayList<>();
            long previousLimit = 0;
            for (int i = 0; i < rates.length; i++) {
                long upperLimit = i < monthlyLimits.length
                        ? monthlyLimits[i] * months
                        : Long.MAX_VALUE;
                long slabUnits =
                        Math.max(0, Math.min(units, upperLimit) - previousLimit);
                if (slabUnits > 0) {
                    BigDecimal amount =
                            BigDecimal.valueOf(slabUnits).multiply(rates[i]);
                    String range;
                    if (i == 0) {
                        range = "First " + upperLimit;
                    } else if (upperLimit == Long.MAX_VALUE) {
                        range = "Above " + previousLimit;
                    } else {
                        range = (previousLimit + 1) + "-" + upperLimit;
                    }
                    charges.add(new SlabCharge(range, slabUnits, rates[i], amount));
                }
                previousLimit = upperLimit;
            }
            return charges;
        }

        private String requiredText(String value, String label) {
            String trimmed = value.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException(label + " is required.");
            }
            return trimmed;
        }

        private BigDecimal parseDecimal(String text, String label,
                                        boolean mustBePositive) {
            try {
                BigDecimal value = new BigDecimal(text.trim());
                if (mustBePositive ? value.compareTo(ZERO) <= 0
                        : value.compareTo(ZERO) < 0) {
                    throw new IllegalArgumentException(mustBePositive
                            ? label + " must be greater than zero."
                            : label + " cannot be negative.");
                }
                return value;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(
                        label + " must be a valid number.");
            }
        }

        private long parseReading(String text, String label) {
            try {
                long reading = Long.parseLong(text.trim());
                if (reading < 0) {
                    throw new IllegalArgumentException(
                            label + " cannot be negative.");
                }
                return reading;
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(
                        label + " must be a valid whole number.");
            }
        }

        private String createBillNumber() {
            return "WB-" + LocalDateTime.now().format(
                    DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
        }

        private String money(BigDecimal amount) {
            return "\u20B9" + amount.setScale(2, RoundingMode.HALF_UP)
                    .toPlainString();
        }

        private void appendInfo(StringBuilder text, String label, String value) {
            text.append(String.format(Locale.US, "%-23s: %s%n", label, value));
        }

        private void appendAmount(StringBuilder text, String label,
                                  BigDecimal amount) {
            text.append(String.format(Locale.US, "%-58s %12s%n",
                    label, money(amount)));
        }

        private String repeat(char character, int count) {
            StringBuilder result = new StringBuilder(count);
            for (int i = 0; i < count; i++) {
                result.append(character);
            }
            return result.toString();
        }
    }

    /*
     * VIEW
     * Builds Swing components, reads field values, and displays model output.
     * It does not calculate bills or decide tariff rules.
     */
    public static class View extends JFrame {
        private static final long serialVersionUID = 1L;

        private final JTextField consumerIdField =
                new JTextField("102345678", 18);
        private final JTextField consumerNameField =
                new JTextField("Animesh Das", 18);
        private final JTextField addressField =
                new JTextField("Chandannagar CCC, Hooghly", 18);
        private final JTextField meterNumberField =
                new JTextField("WBX84920", 18);
        private final JComboBox<String> billingCycleCombo =
                new JComboBox<>(new String[]{
                        "Monthly", "Quarterly (3 Months)"});
        private final JComboBox<String> categoryCombo =
                new JComboBox<>(new String[]{
                        "Domestic (Urban)", "Domestic (Rural)", "Commercial"});
        private final JTextField sanctionedLoadField =
                new JTextField("2.0", 18);
        private final JTextField previousReadingField =
                new JTextField("14520", 18);
        private final JTextField currentReadingField =
                new JTextField("14850", 18);
        private final JTextField meterRentField =
                new JTextField("30.00", 18);
        private final JTextField arrearsField =
                new JTextField("0.00", 18);
        private final JTextField billDateField =
                new JTextField(LocalDate.now()
                        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy")), 18);
        private final JTextArea receiptArea = new JTextArea();
        private final JButton generateButton = new JButton("Generate Bill");
        private final JButton clearButton = new JButton("Clear");
        private final JButton printSaveButton =
                new JButton("Print / Save as TXT");

        private String currentReceipt = "";

        @SuppressWarnings("this-escape")
        public View() {
            super("WBSEDCL Bill Generator");
            setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            setLayout(new BorderLayout(8, 8));

            JPanel inputPanel = createInputPanel();
            JPanel previewPanel = createPreviewPanel();
            JSplitPane splitPane = new JSplitPane(
                    JSplitPane.HORIZONTAL_SPLIT,
                    new JScrollPane(inputPanel), previewPanel);
            splitPane.setResizeWeight(0.38);
            splitPane.setDividerLocation(390);
            add(splitPane, BorderLayout.CENTER);

            setSize(1080, 720);
            setMinimumSize(new Dimension(850, 580));
            setLocationRelativeTo(null);
        }

        private JPanel createInputPanel() {
            JPanel panel = new JPanel(new GridBagLayout());
            GridBagConstraints constraints = new GridBagConstraints();
            constraints.insets = new Insets(5, 8, 5, 8);
            constraints.anchor = GridBagConstraints.WEST;
            constraints.fill = GridBagConstraints.HORIZONTAL;

            int row = 0;
            row = addInputRow(panel, constraints, row,
                    "Consumer ID", consumerIdField);
            row = addInputRow(panel, constraints, row,
                    "Consumer Name", consumerNameField);
            row = addInputRow(panel, constraints, row,
                    "Address / CCC Office", addressField);
            row = addInputRow(panel, constraints, row,
                    "Meter Number", meterNumberField);
            row = addInputRow(panel, constraints, row,
                    "Billing Cycle", billingCycleCombo);
            row = addInputRow(panel, constraints, row,
                    "Connection Category", categoryCombo);
            row = addInputRow(panel, constraints, row,
                    "Sanctioned Load (kVA)", sanctionedLoadField);
            row = addInputRow(panel, constraints, row,
                    "Previous Reading (kWh)", previousReadingField);
            row = addInputRow(panel, constraints, row,
                    "Current Reading (kWh)", currentReadingField);
            row = addInputRow(panel, constraints, row,
                    "Meter Rent (\u20B9)", meterRentField);
            row = addInputRow(panel, constraints, row,
                    "Previous Arrears (\u20B9)", arrearsField);
            row = addInputRow(panel, constraints, row,
                    "Bill Date (DD/MM/YYYY)", billDateField);

            JPanel buttons = new JPanel(new FlowLayout(FlowLayout.CENTER));
            buttons.add(generateButton);
            buttons.add(clearButton);

            constraints.gridx = 0;
            constraints.gridy = row;
            constraints.gridwidth = 2;
            constraints.weightx = 1;
            panel.add(buttons, constraints);
            return panel;
        }

        private int addInputRow(JPanel panel, GridBagConstraints constraints,
                                int row, String label, Component input) {
            constraints.gridy = row;
            constraints.gridx = 0;
            constraints.gridwidth = 1;
            constraints.weightx = 0;
            panel.add(new JLabel(label + ":"), constraints);
            constraints.gridx = 1;
            constraints.weightx = 1;
            panel.add(input, constraints);
            return row + 1;
        }

        private JPanel createPreviewPanel() {
            JPanel panel = new JPanel(new BorderLayout(8, 8));
            receiptArea.setEditable(false);
            receiptArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            receiptArea.setText(
                    "Enter bill details and select Generate Bill to preview the receipt.");
            panel.add(new JScrollPane(receiptArea), BorderLayout.CENTER);

            JPanel buttonPanel = new JPanel(new FlowLayout(FlowLayout.CENTER));
            buttonPanel.add(printSaveButton);
            panel.add(buttonPanel, BorderLayout.SOUTH);
            return panel;
        }

        public void setGenerateAction(java.awt.event.ActionListener listener) {
            generateButton.addActionListener(listener);
        }

        public void setClearAction(java.awt.event.ActionListener listener) {
            clearButton.addActionListener(listener);
        }

        public void setPrintSaveAction(java.awt.event.ActionListener listener) {
            printSaveButton.addActionListener(listener);
        }

        public BillInputData getBillInputData() {
            return new BillInputData(
                    consumerIdField.getText(),
                    consumerNameField.getText(),
                    addressField.getText(),
                    meterNumberField.getText(),
                    (String) billingCycleCombo.getSelectedItem(),
                    (String) categoryCombo.getSelectedItem(),
                    sanctionedLoadField.getText(),
                    previousReadingField.getText(),
                    currentReadingField.getText(),
                    meterRentField.getText(),
                    arrearsField.getText(),
                    billDateField.getText());
        }

        public void displayReceipt(String receipt) {
            currentReceipt = receipt;
            receiptArea.setText(receipt);
            receiptArea.setCaretPosition(0);
        }

        public String getCurrentReceipt() {
            return currentReceipt;
        }

        public void clearForm() {
            consumerIdField.setText("");
            consumerNameField.setText("");
            addressField.setText("");
            meterNumberField.setText("");
            billingCycleCombo.setSelectedIndex(0);
            categoryCombo.setSelectedIndex(0);
            sanctionedLoadField.setText("");
            previousReadingField.setText("");
            currentReadingField.setText("");
            meterRentField.setText("");
            arrearsField.setText("");
            billDateField.setText(LocalDate.now()
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy")));
            currentReceipt = "";
            receiptArea.setText("");
        }

        public void showError(String message) {
            JOptionPane.showMessageDialog(this, message,
                    "Invalid Bill Details", JOptionPane.ERROR_MESSAGE);
        }

        public void showMessage(String message, String title,
                                int messageType) {
            JOptionPane.showMessageDialog(this, message, title, messageType);
        }

        public int choosePrintSaveAction() {
            Object[] options = {"Print", "Save as TXT", "Cancel"};
            return JOptionPane.showOptionDialog(this,
                    "Choose an output action.",
                    "Print / Save Bill",
                    JOptionPane.DEFAULT_OPTION,
                    JOptionPane.QUESTION_MESSAGE,
                    null, options, options[0]);
        }

        public java.io.File chooseSaveFile() {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Save Bill as Text");
            chooser.setSelectedFile(new java.io.File("WBSEDCL-Bill.txt"));
            if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                return chooser.getSelectedFile();
            }
            return null;
        }

        public void printReceipt() throws java.awt.print.PrinterException {
            receiptArea.print();
        }
    }

    /*
     * CONTROLLER
     * Coordinates input from View, validation/calculation in Model,
     * and updating the displayed View.
     */
    public static class Controller {
        private final Model model;
        private final View view;

        public Controller(Model model, View view) {
            this.model = model;
            this.view = view;
            view.setGenerateAction(event -> generateBill());
            view.setClearAction(event -> view.clearForm());
            view.setPrintSaveAction(event -> printOrSave());
        }

        private void generateBill() {
            try {
                BillInput input =
                        model.validateAndCreateInput(view.getBillInputData());
                BillCalculation calculation = model.calculate(input);
                String receipt = model.formatReceipt(input, calculation);
                view.displayReceipt(receipt);
            } catch (IllegalArgumentException ex) {
                view.showError(ex.getMessage());
            }
        }

        private void printOrSave() {
            if (view.getCurrentReceipt().isEmpty()) {
                view.showMessage(
                        "Generate a bill before printing or saving.",
                        "No Bill",
                        JOptionPane.INFORMATION_MESSAGE);
                return;
            }

            int choice = view.choosePrintSaveAction();
            if (choice == 0) {
                try {
                    view.printReceipt();
                } catch (java.awt.print.PrinterException ex) {
                    view.showMessage(
                            "Unable to print bill: " + ex.getMessage(),
                            "Print Error",
                            JOptionPane.ERROR_MESSAGE);
                }
            } else if (choice == 1) {
                saveReceipt();
            }
        }

        private void saveReceipt() {
            java.io.File selectedFile = view.chooseSaveFile();
            if (selectedFile == null) {
                return;
            }

            Path path = selectedFile.toPath();
            try (BufferedWriter writer = new BufferedWriter(
                    new OutputStreamWriter(
                            Files.newOutputStream(path), StandardCharsets.UTF_8))) {
                writer.write(view.getCurrentReceipt());
                view.showMessage(
                        "Bill saved to:\n" + path,
                        "Bill Saved",
                        JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException ex) {
                view.showMessage(
                        "Unable to save bill: " + ex.getMessage(),
                        "Save Error",
                        JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    public static class BillInputData {
        public final String consumerId;
        public final String consumerName;
        public final String address;
        public final String meterNumber;
        public final String billingCycle;
        public final String category;
        public final String sanctionedLoad;
        public final String previousReading;
        public final String currentReading;
        public final String meterRent;
        public final String arrears;
        public final String billDate;

        public BillInputData(String consumerId, String consumerName,
                             String address, String meterNumber,
                             String billingCycle, String category,
                             String sanctionedLoad, String previousReading,
                             String currentReading, String meterRent,
                             String arrears, String billDate) {
            this.consumerId = consumerId;
            this.consumerName = consumerName;
            this.address = address;
            this.meterNumber = meterNumber;
            this.billingCycle = billingCycle;
            this.category = category;
            this.sanctionedLoad = sanctionedLoad;
            this.previousReading = previousReading;
            this.currentReading = currentReading;
            this.meterRent = meterRent;
            this.arrears = arrears;
            this.billDate = billDate;
        }
    }

    public static class BillInput {
        public final String consumerId;
        public final String consumerName;
        public final String address;
        public final String meterNumber;
        public final String billingCycle;
        public final String category;
        public final BigDecimal sanctionedLoad;
        public final long previousReading;
        public final long currentReading;
        public final BigDecimal meterRent;
        public final BigDecimal arrears;
        public final LocalDate billDate;

        public BillInput(String consumerId, String consumerName,
                         String address, String meterNumber,
                         String billingCycle, String category,
                         BigDecimal sanctionedLoad, long previousReading,
                         long currentReading, BigDecimal meterRent,
                         BigDecimal arrears, LocalDate billDate) {
            this.consumerId = consumerId;
            this.consumerName = consumerName;
            this.address = address;
            this.meterNumber = meterNumber;
            this.billingCycle = billingCycle;
            this.category = category;
            this.sanctionedLoad = sanctionedLoad;
            this.previousReading = previousReading;
            this.currentReading = currentReading;
            this.meterRent = meterRent;
            this.arrears = arrears;
            this.billDate = billDate;
        }
    }

    public static class SlabCharge {
        public final String range;
        public final long units;
        public final BigDecimal rate;
        public final BigDecimal amount;

        public SlabCharge(String range, long units, BigDecimal rate,
                          BigDecimal amount) {
            this.range = range;
            this.units = units;
            this.rate = rate;
            this.amount = amount;
        }
    }

    public static class BillCalculation {
        public final long units;
        public final List<SlabCharge> slabCharges;
        public final BigDecimal energyCharge;
        public final BigDecimal fixedCharge;
        public final BigDecimal mvca;
        public final BigDecimal electricityDuty;
        public final BigDecimal gross;
        public final BigDecimal rebate;
        public final BigDecimal netPayable;
        public final BigDecimal afterDueDate;
        public final LocalDate dueDate;
        public final String billNumber;

        public BillCalculation(long units, List<SlabCharge> slabCharges,
                               BigDecimal energyCharge, BigDecimal fixedCharge,
                               BigDecimal mvca, BigDecimal electricityDuty,
                               BigDecimal gross, BigDecimal rebate,
                               BigDecimal netPayable, BigDecimal afterDueDate,
                               LocalDate dueDate, String billNumber) {
            this.units = units;
            this.slabCharges = slabCharges;
            this.energyCharge = energyCharge;
            this.fixedCharge = fixedCharge;
            this.mvca = mvca;
            this.electricityDuty = electricityDuty;
            this.gross = gross;
            this.rebate = rebate;
            this.netPayable = netPayable;
            this.afterDueDate = afterDueDate;
            this.dueDate = dueDate;
            this.billNumber = billNumber;
        }
    }
}
