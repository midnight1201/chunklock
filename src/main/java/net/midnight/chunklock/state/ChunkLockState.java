package net.midnight.chunklock.state;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.midnight.Chunklock;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class ChunkLockState extends SavedData {

	private record Entry(int x, int z, boolean locked, Optional<Identifier> costItem, int remainingCount) {
		private static final Codec<Entry> CODEC = RecordCodecBuilder.create(instance ->
				instance.group(
						Codec.INT.fieldOf("x").forGetter(Entry::x),
						Codec.INT.fieldOf("z").forGetter(Entry::z),
						Codec.BOOL.fieldOf("locked").forGetter(Entry::locked),
						Identifier.CODEC.optionalFieldOf("costItem").forGetter(Entry::costItem),
						Codec.INT.optionalFieldOf("remainingCount", 0).forGetter(Entry::remainingCount)
				).apply(instance, Entry::new)
		);

		private ChunkData toData() {
			return new ChunkData(locked, costItem, remainingCount);
		}

		private static Entry from(long packed, ChunkData data) {
			ChunkPos pos = ChunkPos.unpack(packed);
			return new Entry(pos.x(), pos.z(), data.locked(), data.costItem(), data.remainingCount());
		}
	}

	/**
	 * {@code enabled} / {@code disabled} are optional for migration.
	 * New worlds start unconfigured until seeded from the world-creation gamerule.
	 */
	private record Saved(
			boolean worldInitialized,
			int unlockedCount,
			int difficulty,
			int playerPaidUnlocks,
			Optional<Boolean> enabled,
			Optional<Boolean> legacyDisabled,
			List<Entry> chunks
	) {
		private static final Codec<Saved> CODEC = RecordCodecBuilder.create(instance ->
				instance.group(
						Codec.BOOL.optionalFieldOf("worldInitialized", false).forGetter(Saved::worldInitialized),
						Codec.INT.optionalFieldOf("unlockedCount", 0).forGetter(Saved::unlockedCount),
						Codec.INT.optionalFieldOf("difficulty", ChunklockDifficulty.NORMAL.id()).forGetter(Saved::difficulty),
						Codec.INT.optionalFieldOf("playerPaidUnlocks", 0).forGetter(Saved::playerPaidUnlocks),
						Codec.BOOL.optionalFieldOf("enabled").forGetter(Saved::enabled),
						Codec.BOOL.optionalFieldOf("disabled").forGetter(Saved::legacyDisabled),
						Entry.CODEC.listOf().fieldOf("chunks").forGetter(Saved::chunks)
				).apply(instance, Saved::new)
		);
	}

	public static final Codec<ChunkLockState> CODEC = Codec.withAlternative(
			Saved.CODEC.xmap(ChunkLockState::fromSaved, ChunkLockState::toSaved),
			Entry.CODEC.listOf().xmap(ChunkLockState::fromLegacyEntries, state -> state.toSaved().chunks())
	);

	public static final SavedDataType<ChunkLockState> TYPE = new SavedDataType<>(
			Identifier.fromNamespaceAndPath(Chunklock.MOD_ID, "chunk_state"),
			ChunkLockState::new,
			CODEC,
			DataFixTypes.LEVEL
	);

	private final Map<Long, ChunkData> chunks = new HashMap<>();
	private boolean worldInitialized;
	private int unlockedCount;
	private int difficulty = ChunklockDifficulty.NORMAL.id();
	private int playerPaidUnlocks;
	/** When false, Chunklock gameplay is inactive. */
	private boolean enabled;
	/** True once enablement was chosen (gamerule seed, command, or legacy migration). */
	private boolean enablementConfigured;

	public ChunkLockState() {}

	private static ChunkLockState fromSaved(Saved saved) {
		ChunkLockState state = new ChunkLockState();
		state.worldInitialized = saved.worldInitialized();
		state.unlockedCount = saved.unlockedCount();
		state.difficulty = saved.difficulty();
		state.playerPaidUnlocks = saved.playerPaidUnlocks();
		for (Entry entry : saved.chunks()) {
			state.chunks.put(ChunkPos.pack(entry.x(), entry.z()), entry.toData());
		}
		if (!state.worldInitialized && !state.chunks.isEmpty()) {
			state.worldInitialized = true;
		}
		if (state.unlockedCount == 0) {
			state.unlockedCount = (int) state.chunks.values().stream().filter(d -> !d.locked()).count();
		}

		if (saved.enabled().isPresent()) {
			state.enabled = saved.enabled().get();
			state.enablementConfigured = true;
		} else if (saved.legacyDisabled().isPresent()) {
			state.enabled = !saved.legacyDisabled().get();
			state.enablementConfigured = true;
		} else if (state.worldInitialized || !state.chunks.isEmpty()) {
			// Pre-opt-in saves that already ran Chunklock stay enabled.
			state.enabled = true;
			state.enablementConfigured = true;
		} else {
			state.enabled = false;
			state.enablementConfigured = false;
		}
		return state;
	}

	private static ChunkLockState fromLegacyEntries(List<Entry> entries) {
		ChunkLockState state = new ChunkLockState();
		for (Entry entry : entries) {
			state.chunks.put(ChunkPos.pack(entry.x(), entry.z()), entry.toData());
		}
		state.worldInitialized = !state.chunks.isEmpty();
		state.unlockedCount = (int) state.chunks.values().stream().filter(d -> !d.locked()).count();
		state.enabled = state.worldInitialized;
		state.enablementConfigured = true;
		return state;
	}

	private Saved toSaved() {
		List<Entry> entries = chunks.entrySet().stream()
				.map(e -> Entry.from(e.getKey(), e.getValue()))
				.toList();
		return new Saved(
				worldInitialized,
				unlockedCount,
				difficulty,
				playerPaidUnlocks,
				enablementConfigured ? Optional.of(enabled) : Optional.empty(),
				Optional.empty(),
				entries
		);
	}

	public boolean isEnabled() {
		return enabled;
	}

	public boolean isEnablementConfigured() {
		return enablementConfigured;
	}

	public void setEnabled(boolean value) {
		if (!enablementConfigured || enabled != value) {
			enabled = value;
			enablementConfigured = true;
			setDirty();
		}
	}

	public boolean hasPlayerPaidUnlocks() {
		return playerPaidUnlocks > 0;
	}

	public void recordPlayerPaidUnlock() {
		playerPaidUnlocks++;
		setDirty();
	}

	public ChunklockDifficulty difficulty() {
		return ChunklockDifficulty.fromId(difficulty);
	}

	public void setDifficulty(ChunklockDifficulty value) {
		if (difficulty != value.id()) {
			difficulty = value.id();
			setDirty();
		}
	}

	public void clearProgress() {
		chunks.clear();
		unlockedCount = 0;
		worldInitialized = false;
		playerPaidUnlocks = 0;
		enabled = true;
		enablementConfigured = true;
		setDirty();
	}

	public void clearAndInit(ChunkPos home) {
		chunks.clear();
		chunks.put(home.pack(), ChunkData.UNLOCKED);
		unlockedCount = 1;
		worldInitialized = true;
		playerPaidUnlocks = 0;
		enabled = true;
		enablementConfigured = true;
		setDirty();
	}

	public boolean isWorldInitialized() {
		return worldInitialized;
	}

	public void markWorldInitialized() {
		if (!worldInitialized) {
			worldInitialized = true;
			setDirty();
		}
	}

	public int unlockedCount() {
		return unlockedCount;
	}

	public Optional<ChunkData> get(ChunkPos pos) {
		return Optional.ofNullable(chunks.get(pos.pack()));
	}

	public boolean isLocked(ChunkPos pos) {
		return get(pos).map(ChunkData::locked).orElse(false);
	}

	public boolean isUnlocked(ChunkPos pos) {
		return get(pos).map(data -> !data.locked()).orElse(false);
	}

	public boolean isRestricted(ChunkPos pos) {
		return !isUnlocked(pos);
	}

	public boolean isKnown(ChunkPos pos) {
		return chunks.containsKey(pos.pack());
	}

	public long[] knownPackedChunks() {
		return chunks.keySet().stream().mapToLong(Long::longValue).toArray();
	}

	public void set(ChunkPos pos, ChunkData data) {
		ChunkData previous = chunks.put(pos.pack(), data);
		boolean wasUnlocked = previous != null && !previous.locked();
		boolean nowUnlocked = !data.locked();
		if (!wasUnlocked && nowUnlocked) {
			unlockedCount++;
		} else if (wasUnlocked && !nowUnlocked) {
			unlockedCount = Math.max(0, unlockedCount - 1);
		}
		setDirty();
	}

	public void setLocked(ChunkPos pos, boolean locked) {
		if (locked) {
			set(pos, ChunkData.lockedWithoutCost());
		} else {
			set(pos, ChunkData.UNLOCKED);
		}
	}
}
