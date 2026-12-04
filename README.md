# Ice Pinball

A Minestom server implementing **Ice Pinball** for the Frostbite Game Jam
("Zero Friction" theme): a block-display ball with zero-friction physics
driven entirely by server code — only a constant "gravity toward goal" pull
and collisions with walls/bumpers/flippers change its momentum, never decay.

## Design recap

- Single player type: everyone just left/right clicks their bound flipper.
  No classes, no PvP, no inventory.
- Camera is locked: players spawn in spectator mode riding an invisible
  `item_display` entity (`CameraRig`), giving a fixed top-down view of the
  whole table. Swap that entity's position/rotation later for a second angle.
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
- `pinball/Bumper.java`, `pinball/Flipper.java` — table elements.
- `pinball/PinballGame.java` — score/lives/sidebar/game loop for one table.
- `pinball/CameraRig.java` — spectator + passenger camera lock helper.
- `module/impl/PinballModule.java` — wires it all into the server: creates
  the instance, spawns players onto the camera rig, binds left-click
  (`PlayerHandAnimationEvent`) to the left flipper and right-click
  (`PlayerUseItemEvent`, needs an item in hand) to the right flipper.

## Build & run

```bash
./gradlew shadowJar   # needs a JDK 25 toolchain, see gradle.properties
java -jar build/libs/ice-pinball-0.1.0.jar
```

Connect with an offline-mode 1.21.x client to `localhost:25565`.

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
