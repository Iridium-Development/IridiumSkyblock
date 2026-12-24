package com.iridium.iridiumskyblock.progress;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.DoubleConsumer;

public class Progress {

    private final List<AtomicReference<Double>> parts = new CopyOnWriteArrayList<>();

    public DoubleConsumer addPart() {
        AtomicReference<Double> part = new AtomicReference<>(0.0);
        parts.add(part);
        return part::set;
    }

    public double getFraction() {
        return parts.stream().mapToDouble(AtomicReference::get).average().orElse(0);
    }
}
