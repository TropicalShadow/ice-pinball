# Ice Pinball

A Minestom server implementing **Ice Pinball** for the Frostbite Game Jam
("Zero Friction" theme): a block-display ball with zero-friction physics
driven entirely by server code — only a constant "gravity toward goal" pull
and collisions with walls/bumpers/flippers change its momentum, never decay.

## Design recap

- Lobby → per-table instancing: `TableManager` seats each connecting player
  at a table with a free flipper slot (capacity 2), spinning up a brand new
  `Instance` + `PinballGame` whenever every existing table is full, and
  tearing a table's instance down once both its players have left. Several
  groups can play simultaneously, fully isolated from each other.
- Flipper ownership: the first player at a table owns BOTH flippers (full
  solo control). A second, distinct player joining takes the right flipper,
  splitting it into 2-player co-op; if either leaves, the remaining player
  is promoted back to owning both. Left-click always targets the left
  flipper, right-click the right one - but only fires if you own that side.
- Camera is locked: players spawn in spectator mode riding an invisible
  `item_display` entity (`CameraRig`), giving a fixed top-down view of
  their table. Swap that entity's position/rotation later for a second angle.
- Ball is a `block_display` entity (`Ball`) with manually integrated
  velocity (`vx`, `vz`). No real MC gravity — `PinballTable.GOAL_GRAVITY` is
  added to `vz` every tick instead, pulling the ball toward the drain.
- Flippers (`Flipper`) are fixed trigger zones near the drain, not
  physically-accurate reflectors: triggering one slams the ball with a fixed
  launch vector if it's inside the zone during the active window.
- Bumpers (`Bumper`) do real reflection (incoming vector reflected about the
  bumper's normal) plus a speed boost and score.

## Code map

- `pinball/PinballTable.java` — all tunable geometry/physics constants + the
  flat ice-floor world generator.
- `pinball/Ball.java` — the ball entity + its per-tick physics/collision.
- `pinball/Bumper.java`, `pinball/Flipper.java`, `pinball/FlipperVisual.java`
  — table elements (visuals are a rotating `block_display` paddle).
- `pinball/PinballGame.java` — one table: score/lives/sidebar/flipper
  ownership for its (up to 2) players.
- `pinball/TableManager.java` — the lobby: assigns players to a table with a
  free slot, creates/destroys table instances on demand.
- `pinball/CameraRig.java` — spectator + passenger camera lock helper.
- `module/impl/PinballModule.java` — wires it all into the server: routes
  each connecting player through `TableManager`, spawns their camera rig in
  whichever instance they landed in, and routes left-click
  (`PlayerHandAnimationEvent`) / right-click (`PlayerUseItemEvent`, needs an
  item in hand) to their owned flipper.

## Build & run

```bash
./gradlew shadowJar   # needs a JDK 25 toolchain, see gradle.properties
java -jar build/libs/ice-pinball-0.1.0.jar
```

Connect with an offline-mode 1.21.x client to `localhost:25565`.

## Deployed instance

Live on the agones-k3s cluster (10.10.10.20), deployed via ArgoCD
(`ice-pinball` Application, syncing `k8s/base` from this repo's `main`
branch - push to `main` and it redeploys automatically):

- **Connect:** Java Edition client → `10.10.10.20:30565`
- Image: `10.10.10.20:5000/ice-pinball/server:latest` (built from the
  `Dockerfile` here; rebuild/push manually after a jar change, ArgoCD only
  tracks the k8s manifests, not the image build).
- The cluster's Bedrock fleet (bedwars/bridge/duels/lobby/skywars),
  matchmaker and open-match were scaled to 0 / auto-sync disabled to free
  resources for this. Re-enabling them later needs: restore
  `spec.syncPolicy.automated` on the `bedrockmgn-root`, `bedrockmgn`,
  `matchmaker` and `open-match` ArgoCD Applications (their fleet
  autoscalers were deleted too and will need recreating from the
  BedrockMGN repo).

## Known gaps / next steps (good use of remaining jam time)

- No visible walls/flipper models built yet — the simulation runs on numeric
  bounds in `PinballTable`, but the actual blocks for walls, lane dividers
  and flipper paddles still need to be placed in `PinballTable.generate`.
- No sound/particle feedback on bumper hits or flips (`onBumperHit`/`onFlip`
  hooks are stubbed in `PinballGame` — wire in `net.minestom.server.sound`
  there).
- No launch control (plunger power is fixed) and no "tilt" penalty for
  slamming flippers too fast — both are classic pinball feel upgrades if
  time allows.
- Single shared ball/table for everyone connected; turn-based or
  multi-table support isn't built.
