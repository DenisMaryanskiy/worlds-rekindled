package com.dmaryanskiy.vanillareforged.grove;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import com.dmaryanskiy.vanillareforged.VanillaReforged;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

public record GroveSettings(Map<String, Double> plantWeights, List<Double> stageThresholds,
		double downgradeMargin, double emptyGroundPenalty, int heightLimit) {
	public static final GroveSettings DEFAULT = new GroveSettings(
			Map.of("torchflower", 1.0, "pitcher", 1.0), List.of(12.0, 24.0, 48.0, 96.0), 0.1, 0.2, 3);
	private static final Gson JSON = new GsonBuilder().setPrettyPrinting().create();

	public GroveSettings {
		plantWeights = Map.copyOf(plantWeights);
		stageThresholds = List.copyOf(stageThresholds);
		if (plantWeights.values().stream().anyMatch(w -> !Double.isFinite(w) || w <= 0)
				|| !plantWeights.keySet().containsAll(List.of("torchflower", "pitcher"))
				|| stageThresholds.size() != 4 || !Double.isFinite(downgradeMargin)
				|| downgradeMargin < 0 || downgradeMargin >= 0.5
				|| !Double.isFinite(emptyGroundPenalty) || emptyGroundPenalty < 0
				|| heightLimit < 1 || heightLimit > 8) {
			throw new IllegalArgumentException("Invalid ancient grove settings");
		}
		double previous = 0;
		for (double threshold : stageThresholds) {
			if (!Double.isFinite(threshold) || threshold <= previous) {
				throw new IllegalArgumentException("Grove thresholds must be positive and increasing");
			}
			previous = threshold;
		}
	}

	public static GroveSettings load() {
		Path path = FabricLoader.getInstance().getConfigDir().resolve("worlds-rekindled/grove.json");
		try {
			if (Files.exists(path)) {
				GroveSettings settings = JSON.fromJson(Files.readString(path), GroveSettings.class);
				if (settings == null) {
					throw new IllegalArgumentException("Empty configuration");
				}
				return settings;
			}
			Files.createDirectories(path.getParent());
			Files.writeString(path, JSON.toJson(DEFAULT) + "\n");
		} catch (IOException | RuntimeException e) {
			VanillaReforged.LOGGER.warn("Cannot load {}. Using default ancient grove settings.", path, e);
		}
		return DEFAULT;
	}

	public double weight(String species) {
		return plantWeights.getOrDefault(species, 0.0);
	}

	public double score(Map<String, Integer> counts, int area, int covered, int perimeter) {
		if (area <= 0 || perimeter <= 0) {
			return 0;
		}
		double plants = counts.entrySet().stream()
				.mapToDouble(e -> weight(e.getKey()) * Math.sqrt(e.getValue())).sum();
		double density = Math.clamp((double) covered / area, 0, 1);
		double compactness = Math.min(1, 4 * Math.sqrt(area) / perimeter);
		return plants * density * Math.sqrt(compactness);
	}

	public int stage(double score, int previous) {
		int stage = Math.clamp(previous, 0, stageThresholds.size());
		while (stage > 0 && score + 1.0e-9 < (1 - downgradeMargin) * stageThresholds.get(stage - 1)) {
			stage--;
		}
		while (stage < stageThresholds.size() && score + 1.0e-9 >= stageThresholds.get(stage)) {
			stage++;
		}
		return stage;
	}
}
