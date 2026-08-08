# Chunklock

Fabric mod for Minecraft **26.2** (Java **25**), version **1.0.0**.

Opt-in chunk exploration: one unlocked starting chunk, expand by paying item costs on locked borders.

## Requirements

- Minecraft 26.2
- Fabric Loader ≥ 0.19.3
- Fabric API
- Java 25

## Enabling

Chunklock is **off by default**.

- **New world:** Edit Game Rules → enable `chunklock:enabled`, or
- **In-game (cheats / OP / console):** `/chunklock enable` → confirm with `/chunklock enable confirm`

Disable with `/chunklock disable` (progress is kept, frozen). Reset everything with `/chunklock reset`.

`/chunklock enable|disable` and `/gamerule chunklock:enabled` stay in sync.

## Difficulty

On first join (before any paid unlock), the welcome message lets anyone pick Easy / Normal / Hard / Impossible.

After the first paid unlock, changing difficulty requires cheats (`/chunklock difficulty <mode>`).

## Loop unlocking mode

Optional and off by default. Enable `chunklock:loop_unlocking` in the world-creation game rules, or run:

```
/gamerule chunklock:loop_unlocking true
```

When a paid unlock closes a loop of cardinally connected unlocked chunks, every chunk enclosed by that
loop unlocks automatically. Bonus chunks count toward world progression and cost scaling, but not the
triggering player's scoreboard or advancement rewards.

Creative border collision can optionally be bypassed with:

```
/gamerule chunklock:creative_bypass_collision true
```

This is off by default and affects movement collision only; locked chunks remain protected.

## Commands

| Command | Who | What |
|---------|-----|------|
| `/chunklock difficulty [mode]` | Players early-game; cheats later | Show picker or set difficulty |
| `/chunklock enable` / `confirm` | Cheats / console | Turn Chunklock on |
| `/chunklock disable` / `confirm` | Cheats / console | Turn off (keep progress) |
| `/chunklock reset` / `confirm` | Cheats / console | Wipe progress; re-enable at world spawn chunk |
| `/chunklock debug status` | Cheats + player | Standing chunk state / cost |
| `/chunklock debug lock` / `unlock` / `reroll` | Cheats + player | Debug tools for the chunk you stand in |

World spawn is **not** moved by reset — use `/setworldspawn` if needed.

## Build

```bat
gradlew.bat build
```

Jar output: `build/libs/chunklock-1.0.0.jar` (plus `-sources`).

## License

Apache License 2.0 — see [LICENSE](LICENSE).
