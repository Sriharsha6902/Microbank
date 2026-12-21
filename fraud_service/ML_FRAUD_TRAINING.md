# ML Fraud Detection — Training & Persistence Guide

This guide documents how `fraud_service` currently scores transactions and how to train, calibrate, and persist the ML model when you are ready to implement it.

## 1. Current State

- **Embedded model (`MlFraudModel`):** Real-time online logistic regression over 7 normalized features (`FraudFeatures`) with per-feature contribution explainability and live SGD updates via `POST /fraud/feedback`.
- **Current limitation:** Initial weights (`bias = -4.2`, `weights = [0.42, 0.75, 0.85, 0.25, 1.10, 0.65, 0.70]`) are hand-calibrated priors rather than trained on a labeled dataset, and weights reset on service restart.
- **External adapter (`ExternalMlClient`):** Already wired to `FRAUD_EXTERNAL_ML_ENDPOINT` (`microbank.fraud.external-ml-endpoint`), expecting `POST` JSON of `FraudFeatures.asMap()` and returning `{"probability": 0.0..1.0}`. Falls back cleanly to `MlFraudModel` when unset or unreachable.

## 2. Feature Vector Contract (`FraudFeatures`)

All training data and scoring requests must match this exact 7-feature order:

| Index | Feature | Description |
|---|---|---|
| `0` | `logAmount` | `ln(1 + amount) / 2` |
| `1` | `amountToMeanRatio` | Transaction amount / account rolling mean (clamped `0..5`) |
| `2` | `velocityPerMinute` | Recent transactions per minute for `fromAccountId` |
| `3` | `velocityPerHour` | Recent transactions per hour for `fromAccountId` |
| `4` | `isRoundLargeAmount` | `1.0` if large round thousand-unit amount, else `0.0` |
| `5` | `isOffHoursUtc` | `1.0` if UTC hour is off-hours, else `0.0` |
| `6` | `isNewCounterparty` | `1.0` if `toAccountId` has not been seen recently for `fromAccountId` |

## 3. Implementation Steps

### Step A — Generate a Labeled Training Dataset
Since there is no production banking dataset in-repo, generate `10,000–50,000` synthetic labeled rows (`7` features + `is_fraud` `0/1`):
- **Normal traffic (~95–98%):** moderate `logAmount`, `amountToMeanRatio` around `0.5–1.5`, low velocity, mostly known counterparties.
- **Fraud patterns (~2–5%):** high `velocityPerMinute` / `velocityPerHour` bursts, `amountToMeanRatio >= 3.0`, round large amounts, off-hours UTC, and new counterparties.
- **Live labeling:** You can also run `load-test/` (`smoke` profile) and label specific transactions via `POST /fraud/feedback` (`{"transactionId": "...", "confirmedFraud": true|false}`).

### Step B — Train & Calibrate (Choose Option 1 or Option 2)

#### Option 1: Java-Native Offline Trainer + Weight Persistence (No Python Required)
1. Train logistic regression (with L2 regularization) on the synthetic CSV and output calibrated `bias` and `weights[7]`.
2. Add a `fraud_model_state` table in `fraud_service/src/main/resources/db/schema.sql`:
   ```sql
   CREATE TABLE IF NOT EXISTS fraud_model_state (
       model_id VARCHAR(64) PRIMARY KEY,
       bias DOUBLE PRECISION NOT NULL,
       weights_json TEXT NOT NULL,
       feedback_updates BIGINT NOT NULL DEFAULT 0,
       updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
   );
   ```
3. Load the latest `fraud_model_state` row on startup in `MlFraudModel` (falling back to baseline priors if empty) and persist updates after `POST /fraud/feedback`.

#### Option 2: Standalone Python ML Sidecar (`FRAUD_EXTERNAL_ML_ENDPOINT`)
1. Create a Python service (e.g., `ml-fraud-service/`) with `train.py` (scikit-learn `LogisticRegression` / `RandomForestClassifier` or ONNX) and `app.py` (FastAPI `POST /score` returning `{"probability": <float>}`).
2. Add it to `docker-compose.yaml` and set `FRAUD_EXTERNAL_ML_ENDPOINT=http://ml-fraud-service:8090/score` on `fraud-service`.

## 4. Verification

```powershell
$env:JAVA_HOME = "C:\Users\Sriharsha\.jdks\graalvm-jdk-21.0.7"
.\gradlew.bat :fraud_service:test --no-daemon
```

When running live:
- `GET /fraud/model` — inspect current `bias`, `weights`, and `feedbackUpdates`.
- `POST /fraud/evaluate` — score a sample `TransactionCompletedEvent`.
- `POST /fraud/feedback` — apply an SGD update and confirm `GET /fraud/model` reflects the change.
