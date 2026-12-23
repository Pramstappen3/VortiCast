package com.vorticast.repository;

/** Strongest wind and lowest pressure recorded for one storm. Either is null when it was never recorded. */
public record StormPeak(Integer stormId, Double maxWindSpeedKts, Double minCentralPressureMb) {
}
