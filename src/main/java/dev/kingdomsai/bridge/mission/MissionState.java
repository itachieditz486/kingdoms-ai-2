package dev.kingdomsai.bridge.mission;

public enum MissionState {
    PLANNED, PREPARING, TRAVELLING, ARRIVED, EXECUTING, WAITING, RETURNING, COMPLETED, FAILED, CANCELLED;
    public boolean terminal() { return this == COMPLETED || this == FAILED || this == CANCELLED; }
}
