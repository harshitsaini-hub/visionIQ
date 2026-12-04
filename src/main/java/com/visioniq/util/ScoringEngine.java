package com.visioniq.util;

import com.visioniq.model.Carrier;
import com.visioniq.model.DayWeather;

import java.util.List;
import java.util.Locale;
import java.util.Map;

public class ScoringEngine {

    public record ScoreAuditResult(
            double finalScore,
            double costScore,
            double speedScore,
            double reliabilityScore,
            double modeScore,
            double riskPenalty,
            String breakdown
    ) {}

    public static double calculateScore(Carrier c,
                                        String cargoType,
                                        String priority,
                                        boolean fragile,
                                        boolean perishable,
                                        String weather) {

        double costScore = normalizeInverse(c.getCostPerKg(), 20, 120);
        double speedScore = normalizeInverse(c.getEstimatedDays(), 2, 7);
        double modeScore = getModeScore(c, cargoType);

        double riskPenalty = calculateRiskPenalty(c, fragile, perishable, weather);

        double costWeight = 0.4;
        double speedWeight = 0.4;

        if ("FASTEST".equalsIgnoreCase(priority)) {
            speedWeight = 0.6;
            costWeight = 0.2;
        } else if ("CHEAPEST".equalsIgnoreCase(priority)) {
            costWeight = 0.6;
            speedWeight = 0.2;
        }

        double finalScore = (costScore * costWeight)
                + (speedScore * speedWeight)
                + (modeScore * 0.2)
                - riskPenalty;

        return Math.max(0, Math.round(finalScore * 100.0) / 100.0);
    }

    public static double calculateScoreWithTimeline(Carrier c,
                                                    String cargoType,
                                                    String priority,
                                                    boolean fragile,
                                                    boolean perishable,
                                                    List<DayWeather> timeline) {
        return calculateScoreWithTimeline(c, cargoType, priority, fragile, perishable, timeline, c.getCostPerKg(), c.getEstimatedDays(), null);
    }

    public static double calculateScoreWithTimeline(Carrier c,
                                                    String cargoType,
                                                    String priority,
                                                    boolean fragile,
                                                    boolean perishable,
                                                    List<DayWeather> timeline,
                                                    double avgCost,
                                                    double avgSpeed,
                                                    Map<String, Integer> cargoSuitability) {
        return evaluateWithBreakdown(
                c,
                c.getCostPerKg(),
                c.getEstimatedDays(),
                priority,
                fragile,
                perishable,
                timeline,
                avgCost,
                avgSpeed,
                cargoSuitability
        ).finalScore();
    }

    public static ScoreAuditResult evaluateWithBreakdown(Carrier c,
                                                         double modeledCost,
                                                         int modeledDays,
                                                         String priority,
                                                         boolean fragile,
                                                         boolean perishable,
                                                         List<DayWeather> timeline,
                                                         double avgCost,
                                                         double avgSpeed,
                                                         Map<String, Integer> cargoSuitability) {

        double costScore = normalizeRelative(modeledCost, avgCost);
        double speedScore = normalizeRelative(modeledDays, avgSpeed);
        double modeScore = cargoSuitability != null ? cargoSuitability.getOrDefault(c.getMode(), 65) : 65;
        double reliabilityScore = c.getReliabilityScore();

        double riskPenalty = calculateTimelineRiskPenalty(c, modeledDays, fragile, perishable, timeline);

        double costWeight = 0.3;
        double speedWeight = 0.3;
        double reliabilityWeight = 0.2;
        double modeWeight = 0.2;

        if ("FASTEST".equalsIgnoreCase(priority)) {
            speedWeight = 0.5;
            costWeight = 0.1;
        } else if ("CHEAPEST".equalsIgnoreCase(priority)) {
            costWeight = 0.5;
            speedWeight = 0.1;
        }

        double weightedCost = Math.round((costScore * costWeight) * 100.0) / 100.0;
        double weightedSpeed = Math.round((speedScore * speedWeight) * 100.0) / 100.0;
        double weightedReliability = Math.round((reliabilityScore * reliabilityWeight) * 100.0) / 100.0;
        double weightedMode = Math.round((modeScore * modeWeight) * 100.0) / 100.0;
        double weightedRisk = Math.round(riskPenalty * 100.0) / 100.0;

        double rawScore = Math.round((weightedCost + weightedSpeed + weightedReliability + weightedMode - weightedRisk) * 100.0) / 100.0;
        double finalScore = Math.max(0.0, Math.min(100.0, rawScore));

        String clampedNote = (rawScore < 0.0 || rawScore > 100.0)
                ? String.format(Locale.US, " (clamped from %.2f)", rawScore)
                : "";

        String breakdown = String.format(
                Locale.US,
                "Cost(%.0f%%): %.2f + Speed(%.0f%%): %.2f + Reliability(20%%): %.2f + Mode(20%%): %.2f - RiskPenalty(%.2f) = %.2f/100%s",
                costWeight * 100, weightedCost,
                speedWeight * 100, weightedSpeed,
                weightedReliability,
                weightedMode,
                weightedRisk,
                finalScore,
                clampedNote
        );

        return new ScoreAuditResult(finalScore, costScore, speedScore, reliabilityScore, modeScore, riskPenalty, breakdown);
    }

    private static double normalizeRelative(double value, double average) {
        if (average <= 0) return 50;
        double ratio = value / average;
        double score = 100 - ((ratio - 0.5) * 50);
        return Math.max(0, Math.min(100, score));
    }

    private static double normalizeInverse(double value, double min, double max) {
        if (value <= min) return 100;
        if (value >= max) return 0;
        return ((max - value) / (max - min)) * 100;
    }

    private static double getModeScore(Carrier c, String cargoType) {
        if (cargoType == null) return 60;

        if ("Electronics".equalsIgnoreCase(cargoType)) {
            return "Air".equalsIgnoreCase(c.getMode()) ? 90 : 65;
        }

        if ("Pharma".equalsIgnoreCase(cargoType) || "Documents".equalsIgnoreCase(cargoType)) {
            return "Air".equalsIgnoreCase(c.getMode()) ? 85 : 70;
        }

        if ("Bulk".equalsIgnoreCase(cargoType) || "Heavy".equalsIgnoreCase(cargoType)) {
            return "Road".equalsIgnoreCase(c.getMode()) ? 85 : 60;
        }

        return 65;
    }

    private static double calculateRiskPenalty(Carrier c,
                                               boolean fragile,
                                               boolean perishable,
                                               String weather) {

        double penalty = 0;

        if (fragile && !"Air".equalsIgnoreCase(c.getMode())) {
            penalty += 10;
        }

        if (perishable && c.getEstimatedDays() > 3) {
            penalty += 15;
        }

        if (weather != null && weather.toLowerCase().contains("rain")) {
            if ("Road".equalsIgnoreCase(c.getMode())) {
                penalty += 10;
            }
        }

        return penalty;
    }

    private static double calculateTimelineRiskPenalty(Carrier c,
                                                       int effectiveDays,
                                                       boolean fragile,
                                                       boolean perishable,
                                                       List<DayWeather> timeline) {
        double penalty = 0;

        if (fragile && !"Air".equalsIgnoreCase(c.getMode())) {
            penalty += 10;
        }

        if (perishable && effectiveDays > 3) {
            penalty += 15;
        }

        if (perishable && !c.isColdChainCapable()) {
            penalty += "Rail".equalsIgnoreCase(c.getMode()) ? 25 : 15;
        }

        if (timeline != null) {
            for (DayWeather dw : timeline) {
                if (!dw.isForecastAvailable()) continue;
                String cond = dw.getCondition() != null ? dw.getCondition().toLowerCase() : "";
                Double temp = dw.getTemperature();

                if ("Road".equalsIgnoreCase(c.getMode()) && (cond.contains("rain") || cond.contains("drizzle"))) {
                    penalty += 4;
                }

                if ("Air".equalsIgnoreCase(c.getMode()) && (cond.contains("thunderstorm") || cond.contains("squall"))) {
                    penalty += 8;
                }

                if (perishable && temp != null && temp > 35) {
                    penalty += 5;
                }
            }
        }

        return penalty;
    }

    public static String assignGrade(double score) {
        if (score >= 80) return "A";
        if (score >= 65) return "B";
        if (score >= 50) return "C";
        if (score >= 35) return "D";
        return "F";
    }
}
