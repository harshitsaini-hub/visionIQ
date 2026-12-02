package com.visioniq.model;

import java.util.List;

public class RankedCarrier extends Carrier {

    private double score;
    private int riskScore;
    private String grade;
    private String aiInsight;
    private int confidenceScore;
    private String explanation;
    private List<String> aiReasons;
    private JourneyTimeline timeline;
    private boolean simulatedMetrics = true;
    private double corridorDistanceKm;
    private double baseRatePerKg;
    private String etaFormula;
    private String tariffFormula;
    private String scoreBreakdown;
    private String waypointSource;
    private String telemetryTimestamp;
    private boolean coldChainCompatible = true;
    private String complianceWarning;

    public double getScore() { return score; }
    public void setScore(double score) { this.score = score; }

    public int getRiskScore() { return riskScore; }
    public void setRiskScore(int riskScore) { this.riskScore = riskScore; }

    public String getGrade() { return grade; }
    public void setGrade(String grade) { this.grade = grade; }

    public String getAiInsight() { return aiInsight; }
    public void setAiInsight(String aiInsight) { this.aiInsight = aiInsight; }

    public int getConfidenceScore() { return confidenceScore; }
    public void setConfidenceScore(int confidenceScore) { this.confidenceScore = confidenceScore; }

    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }

    public List<String> getAiReasons() { return aiReasons; }
    public void setAiReasons(List<String> aiReasons) { this.aiReasons = aiReasons; }

    public JourneyTimeline getTimeline() { return timeline; }
    public void setTimeline(JourneyTimeline timeline) { this.timeline = timeline; }

    public boolean isSimulatedMetrics() { return simulatedMetrics; }
    public void setSimulatedMetrics(boolean simulatedMetrics) { this.simulatedMetrics = simulatedMetrics; }

    public double getCorridorDistanceKm() { return corridorDistanceKm; }
    public void setCorridorDistanceKm(double corridorDistanceKm) { this.corridorDistanceKm = corridorDistanceKm; }

    public double getBaseRatePerKg() { return baseRatePerKg; }
    public void setBaseRatePerKg(double baseRatePerKg) { this.baseRatePerKg = baseRatePerKg; }

    public String getEtaFormula() { return etaFormula; }
    public void setEtaFormula(String etaFormula) { this.etaFormula = etaFormula; }

    public String getTariffFormula() { return tariffFormula; }
    public void setTariffFormula(String tariffFormula) { this.tariffFormula = tariffFormula; }

    public String getScoreBreakdown() { return scoreBreakdown; }
    public void setScoreBreakdown(String scoreBreakdown) { this.scoreBreakdown = scoreBreakdown; }

    public String getWaypointSource() { return waypointSource; }
    public void setWaypointSource(String waypointSource) { this.waypointSource = waypointSource; }

    public String getTelemetryTimestamp() { return telemetryTimestamp; }
    public void setTelemetryTimestamp(String telemetryTimestamp) { this.telemetryTimestamp = telemetryTimestamp; }

    public boolean isColdChainCompatible() { return coldChainCompatible; }
    public void setColdChainCompatible(boolean coldChainCompatible) { this.coldChainCompatible = coldChainCompatible; }

    public String getComplianceWarning() { return complianceWarning; }
    public void setComplianceWarning(String complianceWarning) { this.complianceWarning = complianceWarning; }
}
