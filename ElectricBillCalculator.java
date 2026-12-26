import javax.swing.*;
import java.awt.*;

public class ElectricBillCalculator {
    // -----------------------------------------------------------
    //  Model:  Data + calculation logic, all contained here
    // -----------------------------------------------------------
    public static class Model {
        private int unitsConsumed;
        private double ratePerUnit;
        private double fixedCharge;

        public Model() { }
        public Model(int unitsConsumed, double ratePerUnit, double fixedCharge) {
            this.unitsConsumed = unitsConsumed;
            this.ratePerUnit = ratePerUnit;
            this.fixedCharge = fixedCharge;
        }

        //  Encapsulated accessors.
        public int getUnitsConsumed() { return unitsConsumed; }
        public double getRatePerUnit() { return ratePerUnit; }
        public double getFixedCharge() { return fixedCharge; }
        public void setUnitsConsumed(int unitsConsumed) { this.unitsConsumed = unitsConsumed; }
        public void setRatePerUnit(double ratePerUnit) { this.ratePerUnit = ratePerUnit; }
        public void setFixedCharge(double fixedCharge) { this.fixedCharge = fixedCharge; }

        //  Calculation logic.
        public double subtotal() {
            return unitsConsumed * ratePerUnit;
        }
        public double total() {
            return fixedCharge + (unitsConsumed * ratePerUnit);
        }
    }

    // -----------------------------------------------------------
    //  Controller: input + processing
    // -----------------------------------------------------------
    public static class Controller {
        private Model model;
        private SwingView view;

        public Controller(Model model, SwingView view) {
            this.model = model;
            this.view = view;
        }

        public void run() {
            this.view.display(this.model.getUnitsConsumed());
            this.view.setFixedCharge(this.model.getFixedCharge());
            this.view.setCalculateAction(e -> calculate());
            this.view.showView();
        }

        private void calculate() {
            try {
                int units = this.view.getUnitsConsumed();
                double rate = this.view.getRatePerUnit();
                double fixedCharge = this.view.getFixedCharge();

                if (units < 0) {
                    throw new IllegalArgumentException("Units consumed cannot be negative.");
                }
                if (rate < 0) {
                    throw new IllegalArgumentException("Rate per unit cannot be negative.");
                }
                if (fixedCharge < 0) {
                    throw new IllegalArgumentException("Fixed charge cannot be negative.");
                }

                this.model.setUnitsConsumed(units);
                this.model.setRatePerUnit(rate);
                this.model.setFixedCharge(fixedCharge);
                this.view.displayResult(this.model.subtotal(), this.model.total());
            } catch (NumberFormatException ex) {
                this.view.showError("Please enter valid numeric values.");
            } catch (IllegalArgumentException ex) {
                this.view.showError(ex.getMessage());
            }
        }
    }

    // -----------------------------------------------------------
    //  View: Swing GUI
    // -----------------------------------------------------------
    public static class SwingView extends JFrame {
        private final JTextField unitsField = new JTextField(12);
        private final JTextField rateField = new JTextField(12);
        private final JTextField fixedChargeField = new JTextField(12);
        private final JLabel subtotalLabel = new JLabel("Subtotal: 0.00");
        private final JLabel totalLabel = new JLabel("Total: 0.00");
        private final JButton calculateButton = new JButton("Calculate");

        public SwingView() {
            super("Electric Bill Calculator");
            setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
            setLayout(new GridBagLayout());
            setResizable(false);

            GridBagConstraints constraints = new GridBagConstraints();
            constraints.insets = new Insets(8, 8, 8, 8);
            constraints.anchor = GridBagConstraints.WEST;

            constraints.gridx = 0;
            constraints.gridy = 0;
            add(new JLabel("Units consumed:"), constraints);
            constraints.gridx = 1;
            add(unitsField, constraints);

            constraints.gridx = 0;
            constraints.gridy = 1;
            add(new JLabel("Rate per unit:"), constraints);
            constraints.gridx = 1;
            add(rateField, constraints);

            constraints.gridx = 0;
            constraints.gridy = 2;
            add(new JLabel("Fixed charge:"), constraints);
            constraints.gridx = 1;
            add(fixedChargeField, constraints);

            constraints.gridx = 0;
            constraints.gridy = 3;
            constraints.gridwidth = 2;
            constraints.anchor = GridBagConstraints.CENTER;
            add(calculateButton, constraints);

            constraints.gridy = 4;
            constraints.anchor = GridBagConstraints.WEST;
            add(subtotalLabel, constraints);

            constraints.gridy = 5;
            add(totalLabel, constraints);

            pack();
            setLocationRelativeTo(null);
        }

        public void display(int unitsConsumed) {
            unitsField.setText(String.valueOf(unitsConsumed));
        }

        public void setFixedCharge(double fixedCharge) {
            fixedChargeField.setText(String.format("%.2f", fixedCharge));
        }

        public int getUnitsConsumed() {
            return Integer.parseInt(unitsField.getText().trim());
        }

        public double getRatePerUnit() {
            return Double.parseDouble(rateField.getText().trim());
        }

        public double getFixedCharge() {
            return Double.parseDouble(fixedChargeField.getText().trim());
        }

        public void setCalculateAction(java.awt.event.ActionListener listener) {
            calculateButton.addActionListener(listener);
        }

        public void displayResult(double subtotal, double total) {
            subtotalLabel.setText(String.format("Subtotal: %.2f", subtotal));
            totalLabel.setText(String.format("Total: %.2f", total));
        }

        public void showError(String message) {
            JOptionPane.showMessageDialog(this, message, "Input Error",
                    JOptionPane.ERROR_MESSAGE);
        }

        public void showView() {
            setVisible(true);
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> {
            Model model = new Model();
            Controller controller = new Controller(model, new SwingView());
            controller.run();
        });
    }
}