
public class claseclassification {

    public static void main(String[] args) {

        int caseId = 1001;
        int priority = 1;
        int pendingDays = 8;

        boolean isResolved = false;

        System.out.println("Case ID: " + caseId);

        // Classify priority
        if (priority == 1) {
            System.out.println("Priority: HIGH");
        } else if (priority == 2) {
            System.out.println("Priority: MEDIUM");
        } else if (priority == 3) {
            System.out.println("Priority: LOW");
        } else {
            System.out.println("Invalid priority");
        }

        // Check whether case is overdue
        if (!isResolved && pendingDays > 7) {
            System.out.println("Status: OVERDUE");
        } else {
            System.out.println("Status: WITHIN SLA");
        }

        // Determine case status
        String status = isResolved
                ? "RESOLVED"
                : "OPEN";

        System.out.println("Case Status: " + status);
    }
}
