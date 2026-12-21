package microbank.fraud_service.ml;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Self-contained online logistic regression model for real-time fraud scoring
 * with per-feature contribution explainability and SGD feedback updates.
 */
@Component
public class MlFraudModel {
    private final double learningRate;
    private double bias;
    private final double[] weights;
    private long feedbackUpdates;

    public MlFraudModel(@Value("${microbank.fraud.learning-rate:0.05}") double learningRate) {
        this.learningRate = learningRate;
        // Domain-calibrated baseline weights for normalized features:
        // [logAmount, amountToMeanRatio, velocityPerMinute, velocityPerHour, isRoundLargeAmount, isOffHoursUtc, isNewCounterparty]
        this.bias = -4.2;
        this.weights = new double[]{
                0.42, // logAmount (ln(1 + amount) scaled by 1/2)
                0.75, // amountToMeanRatio (clamped 0..5)
                0.85, // velocityPerMinute
                0.25, // velocityPerHour
                1.10, // isRoundLargeAmount
                0.65, // isOffHoursUtc
                0.70  // isNewCounterparty
        };
    }

    public record Prediction(double probability, int riskScore, Map<String, Double> contributions, String topReason) {
    }

    public synchronized Prediction predict(FraudFeatures features) {
        double[] x = features.toVector();
        String[] names = FraudFeatures.featureNames();
        double logit = bias;
        Map<String, Double> contributions = new LinkedHashMap<>();
        String topFeature = "LOW_RISK";
        double maxContribution = 0.0;

        for (int i = 0; i < x.length; i++) {
            double c = weights[i] * x[i];
            logit += c;
            contributions.put(names[i], round4(c));
            if (c > maxContribution && c > 0.35) {
                maxContribution = c;
                topFeature = names[i];
            }
        }
        double prob = sigmoid(logit);
        int score = (int) Math.round(Math.max(0.0, Math.min(1.0, prob)) * 100.0);
        return new Prediction(prob, score, contributions, topFeature);
    }

    /**
     * Performs one stochastic gradient descent (SGD) step on binary cross-entropy loss.
     */
    public synchronized void update(FraudFeatures features, boolean confirmedFraud) {
        double[] x = features.toVector();
        double target = confirmedFraud ? 1.0 : 0.0;
        double pred = predict(features).probability();
        double error = target - pred;
        bias += learningRate * error;
        for (int i = 0; i < weights.length; i++) {
            weights[i] += learningRate * error * x[i];
        }
        feedbackUpdates++;
    }

    public synchronized Map<String, Object> snapshot() {
        Map<String, Double> namedWeights = new LinkedHashMap<>();
        String[] names = FraudFeatures.featureNames();
        for (int i = 0; i < names.length; i++) {
            namedWeights.put(names[i], round4(weights[i]));
        }
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("modelType", "OnlineLogisticRegression");
        info.put("bias", round4(bias));
        info.put("learningRate", learningRate);
        info.put("feedbackUpdates", feedbackUpdates);
        info.put("weights", namedWeights);
        return info;
    }

    private double sigmoid(double z) {
        if (z >= 0) {
            double e = Math.exp(-z);
            return 1.0 / (1.0 + e);
        } else {
            double e = Math.exp(z);
            return e / (1.0 + e);
        }
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
