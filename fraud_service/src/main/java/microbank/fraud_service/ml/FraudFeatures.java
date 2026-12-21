package microbank.fraud_service.ml;

import java.util.LinkedHashMap;
import java.util.Map;

public record FraudFeatures(
        double logAmount,
        double amountToMeanRatio,
        double velocityPerMinute,
        double velocityPerHour,
        double isRoundLargeAmount,
        double isOffHoursUtc,
        double isNewCounterparty
) {
    public double[] toVector() {
        return new double[]{
                logAmount,
                amountToMeanRatio,
                velocityPerMinute,
                velocityPerHour,
                isRoundLargeAmount,
                isOffHoursUtc,
                isNewCounterparty
        };
    }

    public Map<String, Double> asMap() {
        Map<String, Double> m = new LinkedHashMap<>();
        m.put("logAmount", logAmount);
        m.put("amountToMeanRatio", amountToMeanRatio);
        m.put("velocityPerMinute", velocityPerMinute);
        m.put("velocityPerHour", velocityPerHour);
        m.put("isRoundLargeAmount", isRoundLargeAmount);
        m.put("isOffHoursUtc", isOffHoursUtc);
        m.put("isNewCounterparty", isNewCounterparty);
        return m;
    }

    public static String[] featureNames() {
        return new String[]{
                "logAmount",
                "amountToMeanRatio",
                "velocityPerMinute",
                "velocityPerHour",
                "isRoundLargeAmount",
                "isOffHoursUtc",
                "isNewCounterparty"
        };
    }
}
