package io.github.connerkward.caravanencounters.graph;

import net.minecraft.core.BlockPos;

/** Node snapshot used for exclusion checks (hostiles never spawn inside a VILLAGE/INN exclusion radius). */
public record NodeInfo(String id, String type, BlockPos pos) {}
