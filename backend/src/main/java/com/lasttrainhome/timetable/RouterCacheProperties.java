package com.lasttrainhome.timetable;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

/**
 * @param maxSize the most memory for all graphs and their searches together, as an estimate
 * @param searchesPerGraph the part of it that the searches on one graph may use
 * @param idle how long a graph or a search stays without being used
 */
@ConfigurationProperties("router-cache")
public record RouterCacheProperties(DataSize maxSize, DataSize searchesPerGraph, Duration idle) {
}
