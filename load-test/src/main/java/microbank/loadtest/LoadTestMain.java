package microbank.loadtest;

/**
 * Entry point for the isolated MicroBank architecture & consistency load test.
 */
public final class LoadTestMain {

    private LoadTestMain() {
    }

    public static void main(String[] args) throws Exception {
        LoadTestConfig config = LoadTestConfig.fromArgs(args);
        LoadTestRunner runner = new LoadTestRunner(config);
        ReportWriter.LoadTestReport report = runner.run();
        if (!report.allInvariantsPassed()) {
            System.err.println("One or more banking consistency invariants FAILED.");
            System.exit(1);
        }
    }
}
