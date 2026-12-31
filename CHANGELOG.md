# Changelog

## 0.4.1 — 31 December 2026

Two bugs reported from the 0.4.0 launch.

### Fixed — guns no longer bounce in the hand when fired

A regression from 0.4.0's aim-down-sights work, and one I recorded as an
accepted trade in a commit message rather than raising. Adding ADS meant
dropping `ItemAnimationId` from every shoot interaction, which silently removed
the gun-kick clip from hip fire as well.

Putting it back is not a one-line change, because **an animation id resolves
against the item's own BASE animation set, never the set that is currently
playing.** Asking for `"Shoot"` therefore always fetches the hip-fire clip, and
playing that while scoped tears the gun out of the aim pose. One shoot
interaction cannot kick in one stance and hold the pose in the other.

Two mechanisms were tried before the one that works, and both failures are worth
keeping:

- **`Forks.Primary` on the ADS charge.** This is what vanilla uses for shield,
  mace, battleaxe and dagger guards, and it does route correctly. But a fork runs
  *outside* the item's `Primary` wrapper, and that wrapper is what carries
  `Cooldown`, `SkipCooldownReset` and `RequireNewClick` — so aiming turned the
  AR14 and FAMP10 into single-shot. Every vanilla fork body contains nothing but
  `Interactions`, which is the tell that it is built for one-shot actions.
- **Restoring the id unconditionally.** Gives the kick back everywhere and breaks
  ADS, which is where this started.

The fix branches *inside* the Primary chain, where the wrapper never notices:

```
Primary (Cooldown / RequireNewClick / Rules all untouched)
  └─ StatsCondition(ammo)
       └─ Next → EffectCondition("Spellshot_Aiming")
                   ├─ Next   → <Gun>_Shoot_Aimed   (no id, pose holds)
                   └─ Failed → <Gun>_Shoot         (id, gun kicks)
```

`<Gun>_ADS` became a Serial that applies the `Spellshot_Aiming` marker before the
charge and clears it on `Spellshot_Aim_End` afterwards — on release, cancel or
death alike. The marker also carries a 30s `Duration` as a backstop, so a chain
that ends without reaching the clear costs a hip-fire kick animation for half a
minute rather than pinning the player in "aiming" forever.

Eleven `_Aimed` twins were added. The Famas needed two levels, because its burst
is a Serial of three bullets; the Revolver likewise, because its Primary charges
before it shoots.

### Fixed — items could be dropped in moshpit

Not a regression — nothing had ever prevented it, and it went unnoticed until
launch. A dropped gun is one another player can pick up, which hands them a
weapon their level may not have unlocked and routes around `LoadoutService`,
and it strands the owner weaponless until respawn.

`NoItemDropOutsideCreativeSystem` vetoes it, in the same shape as the existing
`NoBreakOutsideCreativeSystem` next door. Creative is exempt so arenas can still
be built.

It listens to **`DropItemEvent.PlayerRequest`**, which matters: `DropItemEvent`
itself is only a holder that nothing fires, so a system registered against it
would compile, register and silently never run. Of the two nested events,
`PlayerRequest` is the player's own action from `InventoryPacketHandler`, while
`Drop` is fired by `ItemUtils` for any dropped-item spawn and vetoing it would
block server-side drops too.


## 0.4.0 — 30 December 2026

The art release. Every weapon, utility and killstreak asset in the pack is now
original work rather than upstream Everlands art, every firearm aims down
sights, and PVE exists as a playable prototype.

### Added — aim down sights on every firearm

Each gun gets an `*_ADS` Wielding interaction and an `*_Aimed` animation set,
swapped in while Secondary is held and dropped on release. Zoom, mouse
sensitivity and pullback are per weapon. Recoil is a single toned-down kick
rather than a sustained shake, so it reads without throwing the gun off target.

Two engine behaviours are worth recording, both found the hard way:

- **`PullbackConfig` is read only from the BASE animation set.** An override in
  an `*_Aimed` child set is accepted, ignored, and never warned about — the same
  resolution trap as `ItemAnimationId`.
- **An animation id resolves against the item's own base set,** not against the
  set that is currently playing. An aimed set's `Shoot` entry is therefore never
  reached. Firing keeps the aim pose only because no shoot interaction asks for
  an animation at all.

### Added — the M40 scope no longer shows your own hand

`HideFirstPersonHeldItem` hides the weapon but not the player's arms, and
`InteractionEffects` in 0.8.3 has no flag for them — `hideFirstPersonHeldItem`
is the only field. With a 10x overlay filling the screen, a forearm sat inside
the scope circle.

Vanilla's own test sniper sidesteps this by setting no animation at all, which
would cost the third-person shouldered pose. Instead `Sniper_Aimed`'s nine
FirstPerson entries now point at `M40/Scoped_FPS.blockyanim`: a copy of vanilla
`Aim_FPS` with both arm bones dropped 220 units below the camera and
`shapeVisible` false on all six arm nodes. ThirdPerson still plays vanilla
`Aim`, so other players see the rifle shouldered as before.

### Changed — every weapon and utility is original geometry

Rebuilt in Blockbench, not recoloured. Gunmetal bodies, chamfered steel panel
edges, blue arcane conduits.

| Asset | Cubes | Was | Notes |
|---|---|---|---|
| Famas | 51 | upstream | bullpup energy carbine |
| DoubleBarrel | 53 | upstream | |
| Thompson | 60 | upstream | mobster tommy gun, walnut and brass, glowing drum |
| M40 | 50 | upstream | marksman rifle, bipod, long tube scope |
| CombatKnife | 36 | 20 | glowing fuller, sawback spine |
| FragGrenade | 44 | 7 | blue arcane core |
| ImpactGrenade | 38 | 5 | **amber** core and a crush nose |
| Syringe | 30 | 10 | steel cage around a glowing vial |
| radio | 31 | 4 | beacon handset |
| missile | 45 | 10 | ribbed casing, arcane nose |
| jet | 83 | 60 | delta wings, twin nacelles, cyan nozzles |

The two grenades are deliberately different colours. Frag is blue like
everything else; impact is amber, so they read apart at a glance in the hotbar
rather than only by icon.

Every rebuild keeps the original node names, pivots and bounding envelope, so
no animation clip breaks. Three needed care:

- **DoubleBarrel** — 13 clips drive `DBbody`, `DBBarrel` and
  `DBFirestarterL/R`, and `DBBarrel` hinges about `(0,17,25)` for the
  break-open reload.
- **Thompson** — `ReloadFPAR14` / `ReloadAR14` drop the drum via `ThompsonMag`,
  and the body hangs off a `ThompsonBody` *quad* node rather than a plain group.
- **Syringe** — `UseSyringe` drives `SyringeLiquid` with `shapeStretch`
  keyframes for the drain, so that node must stay a box with a real shape. Its
  offset and height are unchanged; only its width differs.

**Leftover VFX quads keep their transforms but have their UVs repointed at a
transparent block.** They carried offsets aimed at the old, smaller sheets; on
the new textures those offsets landed on opaque grey and rendered as small
slabs floating beside the gun.

**The Famas also had to clear the near clip plane.** Geometry inside roughly
`X -2.5..2.5, Y 24..32, Z -20..-7` crosses it while aiming and fills the lower
screen with black. This was diagnosed by bisection, not by reasoning: the
cubes' Y ranges do not even overlap, so nothing was ever "inside" anything. The
new model is clear of that zone.

`Tomy.blockymodel` and `Tomy.png` are deleted. Nothing loaded them — the
Thompson item has always pointed at `Tomy_Detailed`, which is why the gun was
already hextech while the unreferenced `Tomy.png` was still upstream brown.

### Removed — the upstream Everlands weapon skins

AR14 Blossom, M1911 Phoenix, Revolver Gold, Thompson Scorching Sun and an
unnamed Tomy texture came from the original Everlands pack rather than this
project, so they go on provenance grounds rather than taste.

Nothing referenced them: both `ProgressionConfig.skins` and
`PermissionSkinConfig.skins` default to `emptyList()`, no code or config names
a skin id, and no `users.json` records one as equipped. Checked before
deleting, because a referenced-but-absent asset is dropped silently by the
validator.

**The skin system stays.** `SkinProvider`, `PermissionSkinsProvider` and
`ProgressionSkinProvider` are ours and work; PVE cosmetic unlocks are meant to
use them. Only the borrowed art is gone.

### Added — PVE, playable behind `/pve`

PVE runs on its own instance, reached from a PVE button in the lobby.
Separating it from moshpit removes the run-length ceiling — there is no vote
rotation to block — at the cost of a third AMP instance, a third module, and
progression that is split from PVP by default.

Design decisions recorded in `PVE-DESIGN.md`: records rather than levels as the
visible reward, **unlocks are sidegrades, not upgrades** (a veteran opening zone
0 with something that outclasses the zone 2 reward kills the mode's core beat),
and death is a down with a 20-second revive window, spectate on timeout, and
return to the lobby only on a solo death or a party wipe.

The wave loop is implemented and measured, not theoretical:

- `PveEnemyComponent` tags each alien with the wave that spawned it. The id is
  monotonic rather than the wave number, so an alien left alive across a restart
  cannot decrement a wave it was never part of.
- `PveEnemyDeathSystem` is `MiniGameDeathHandler` with one change: it queries
  `PveEnemyComponent` instead of `Player.getComponentType`, so an alien killed by
  fall damage or by another alien still counts.
- `/pve roles | spawn | run | stop | status | clear`. `roles` reads
  `NPCPlugin.getRoleTemplateNames(true)`, filtering on the same `isSpawnable()`
  flag that separates Variants from abstract templates.

Verified in game on 30 December: `/pve spawn Crawler_Void 5` cleared on the last
kill, and `/pve run` chained 3 → 5 → 7 and announced ZONE CLEARED.

**Finding: removal is not a death.** Clearing a live enemy with
`RemoveReason.REMOVE` produces no death event, no decrement and no wave clear —
the counter stays up forever. Correct for a kill count, wrong for a wave
tracker, and a stale-ref sweep is still owed.

### Fixed — aliens vanished the instant they landed a hit

shadowJar relocates `com.google.common` → `net.spellshot.shaded.guava`.
Flogger's `LoggingApi` lives at `com.google.common.flogger` and is the **return
type** of `HytaleLogger.atWarning()`, so the relocation rewrote the return type
in our bytecode while the server's `HytaleLogger` kept returning the real one.
Compiles clean, dies on first call:

```
NoSuchMethodError: 'net.spellshot.shaded.guava.flogger.LoggingApi
 com.hypixel.hytale.logger.HytaleLogger.atWarning()'
```

The only live call sat in the branch taken when a damager has no `PlayerRef` —
a branch that had never executed, because nothing but a player had ever damaged
a player in moshpit. PVE is the first thing to produce a non-player damager. The
error lands inside a damage event, which the engine handles by logging
`Exception while ticking entity interactions! Removing!` and deleting the
attacking entity. In game it looked exactly like an NPC config problem, and was
debugged as one for a while.

Both call sites moved to slf4j, and both shadowJar blocks now exclude
`com.google.common.flogger.**` from relocation. We bundle no Flogger of our own.

### Added — tooling

- `.\gradlew :moshpit:fetchServerSources` — Update 8 publishes a `-sources`
  artifact for the first time. Nothing compiles against it, so it is a separate
  non-transitive configuration. It is what finally settled the NPC spawn entry
  point that reading the constant pool by hand could not.
- `DumpStall.ps1` — three `jstack` dumps five seconds apart for the world-thread
  stall. Finds the PID with `jps`, falls back to `Get-CimInstance Win32_Process`.
  Run it from a **second** PowerShell window; typing into the one running the
  server kills the server.

### Changed — versioning

`0.4.0` across all eight declarations: the Gradle version in the buildSrc
convention and the three modules, and the `Version` field in all four manifests.
`ServerVersion` stays `^0.8.3` — the API did not change.

### Not verified

- **The jet and the bomb have never been seen in game.** Call an airstrike.
- The Famas reload and shoot clips were keyframed against the old bolt and
  magazine positions, so their travel may read slightly off.
- The Blockbench→Hytale face-name mapping (`north→front`, `east→right` and so
  on) is reasoned, not proven. A wrong guess would show as a swapped texture on
  one face.
- World backups for the AMP instances are still not taken.


## Unreleased

### ⚠ Deploy this before touching arenas again

The arena data-loss bug below is live on AMP right now. Until the new jar is
installed, any restart can wipe every marker in the world.

1. **Stop** the AMP moshpit instance.
2. Upload `moshpit-plugin.jar`.
3. Upload `universe/worlds/Moshpit/resources/MiniGameArenaResource.json`.
4. Start, and confirm the log says `Arena marker store registered`.

If you ever see `ARENAS ARE DISABLED`, stop the server **before** it saves.

---

### Fixed — arena data loss ‼

**A restart could silently destroy every arena marker in the world.** This is what
ate the new Nuketown spawns.

`MiniGameArenaManager.setup()` runs twice on every boot: once from its `@OnSetup`
annotation, and again from an explicit call in `MiniGameEngine.setup()`. The second
call throws `id 'MiniGameArenaResource' already exists!`, which the old code caught
and logged as a single `WARN`.

When that failure leaves `MiniGameArenaResource.resourceType` unset — it is
`lateinit` — the consequences cascade silently:

1. Every `World.arenaResource` access throws.
2. `MiniGameArena.locations` catches that and returns an empty map.
3. Nothing teleports: no spawn on death, no spawn at round start, no power-ups,
   no airstrike, no hardpoint.
4. **The next world save writes those empty entries back over the file**, and the
   markers are gone from disk.

Registration is now idempotent, so the second call is a no-op. Success logs
`Arena marker store registered`; failure logs at `ERROR`, states that arenas are
disabled, and warns that a save will overwrite the marker file.

**Marker writes were impossible.** `ObjectMapCodec` wraps everything it decodes in
`Collections.unmodifiableMap`, regardless of the mutable supplier it is handed. So
`arena.entries` and each entry's `locations` were read-only once loaded from disk,
and `/arena loc set` threw a bare `UnsupportedOperationException` with no message.
Writes now go through `setLocation` / `removeLocation`, which copy before mutating.
`loc set` also echoes the coordinates it recorded.

### Fixed — commands

**`/arena loc set` never worked in this port.** Three faults in sequence:

- The command DSL registered only one level of subcommands, so a `collection`
  nested inside another had its children silently dropped. `arena loc` resolved to
  a zero-argument leaf and reported a confusing argument-count error.
- Once registration recursed, it attached each node to its parent *before*
  populating it. `AbstractCommand` finalises a subcommand when it is added, so
  filling `loc` afterwards threw `Cannot add new subcommands when a command has
  already completed registration` and took the plugin down at boot. Registration is
  now depth-first, attaching each node to its parent last.
- Container nodes were built as `AbstractPlayerCommand`. Vanilla uses
  `AbstractCommandCollection` for every non-leaf node; the difference is
  `isNoArgVariant()`, which tells the dispatcher that trailing tokens belong to a
  subcommand. Without it the root rejected input before consulting its own
  subcommand table.

**Command handlers failed completely silently.** Every handler ran inside a `launch`
with no exception handler on a bare `world.execute` dispatcher, wrapped in
`try { } finally { }` with no `catch`. A throw reached nothing — no log, no message,
no trace. That is what hid the fault above through four deploy cycles. Handlers now
log with the command name and report the failure to the sender, and log on entry so
"never dispatched", "never ran" and "threw" are distinguishable.

### Fixed — gameplay

**`/moshpit stopserver` evacuated nobody.** It called `EverlandsLeave.leaveAll()`
with no arguments, resolving to the `vararg` overload with an empty array. The
countdown ran, the broadcast went out, and every player stayed where they were. It
now refers everyone to the lobby and reports how many. The `vararg` overload has
been **removed** rather than fixed — it had one caller, the broken one.

**`MiniGame.json` did not set `Player.MovementConfig`.** The same omission broke
sprinting in the lobby. Added explicitly rather than by inheriting
`Parent: Default`, which would also have pulled in `HitboxCollisionConfig:
SoftCollision` and altered player-to-player collision on a live PvP server.

### Fixed — publishing

**The entire Kotlin codebase was excluded from git.** `.gitignore` contained a bare
`everlands/`, meant for the runtime progression store. Unanchored gitignore patterns
match at any depth, and every source file lives under `net/everlands/` — so that one
line dropped all 161 source files. The published repository had assets, worlds and
documentation, but nothing that compiles. Now anchored (`/everlands/`,
`*/server/everlands/`). Tracked files: 529 → 690.

**Player-data rules did not match at depth.** `universe/players/` and
`universe/memories*` were anchored to the repository root, so they never covered
`lobby/server/universe/players/` or the moshpit equivalent. Both are now
`**/universe/...`, verified with `git check-ignore`.

**The moshpit arena world is now published**, extracted rather than archived, with
the 8,451 third-party player save files filtered out.

### Changed — arenas

**Nuketown is now team-capable.** The rebuilt arena carries 51 markers — 20 plain
spawns, 8 ODA, 8 SENTINEL, 3 hardpoints, 8 power-ups, and the airstrike set — where
the original had plain spawns only. It has been promoted into `TEAM_READY_ARENAS`,
so every mode now draws from the full six-arena rotation and the FFA-only special
case is gone.

Two marker sets are inert and always were, ignored because they do not match the
prefixes the code looks for:

- `nuketown`: `airstrike:pos3` — only `pos1` and `pos2` are read, as opposite
  corners of the box missiles land in.
- `rust`: `spawn11` … `spawn25`, 13 markers missing the colon, so that map runs on
  13 spawns rather than 26.

### Changed — error handling

A measured sweep, not a blanket rewrite. Of 73 `runCatching` blocks, 49 already
handled failure and 17 were deliberate fallbacks; 8 genuinely discarded errors. Of
50 broad `catch` blocks, 47 already logged. Fixed where a silent failure produced a
baffling symptom:

| Site | Symptom when it failed |
|---|---|
| `MiniGameArenaManager` registration | Nothing teleports; marker file destroyed on save |
| `BeanScanner` bean registration | Feature silently does not exist |
| `UserStore` shutdown-hook save | Players lose levels after a restart, no trace |
| `UserStore` corrupt-file rename | The only copy of the bad file is overwritten |
| `Leaderboard.decode` | "Waiting for game server" — same as empty Redis |
| `LobbyCommand` page open | `/servers` does nothing; it is the only way out |
| `SpectatorManager` camera reset ×2 | Player stuck spectating until reconnect |
| `PlayerDisconnectListener` | Was `// Ignore` |

Four `println` and four `printStackTrace` replaced with the logger; both are now
zero repository-wide. Three sites remain deliberately silent, each with a comment
saying why.

### Changed — duplication

- **Three round clocks became one.** `GunGameCountdown` and `OITCCountdown` were
  byte-identical apart from doc comments; `FFACountdown` differed only in which enum
  and XP table it named. Now one `KillRaceCountdown` plus three ~20-line subclasses.
- **Three team strategies became one.** `TDMTeamStrategy`, `HardpointTeamStrategy`
  and `EliminationTeamStrategy` were the same class with a different participant
  type. Now `BalancedTeamStrategy` with a `participantProvider`.
- **K/D is defined once**, in `killDeathRatio`. It was computed in `LeaderboardRow`,
  `LeaderboardPublisher` and `StatsContainer`.

### Added — local test server

`StartServer.bat` used to run `:moshpit:runDevServer`, a Gradle task that does not
exist in this build — a leftover from Everlands' hyboot setup. It now builds the
plugin, assembles a scratch server in `.local-test/` against a **copy** of the world,
and starts Hytale. Output is teed to `.local-test/server.log`.

Two things it has to get right, both of which cost time to find:

- **`--assets` must be passed.** Its default is `../HytaleAssets`, a directory that
  does not exist. Without it the server logs `Skipping pack at HytaleAssets` and
  then no vanilla asset exists at all — no `DamageCause`, no `Weather`, no
  `ItemQuality`, no animations — and the boot dies on
  `Missing default DamageCause assets`.
- **The server jar and `Assets.zip` must be the same version.** Both are taken from
  the game install so they cannot drift.

### Changed — configuration

Server addresses can be overridden by environment variable (`SPELLSHOT_GAME_HOST`,
`SPELLSHOT_LOBBY_HOST`, `SPELLSHOT_DISCORD_INVITE`). Nothing is required — the
compiled defaults still point at the Spellshot deployment and work unchanged.

> Note for forks: those defaults are a **live public server**. Change
> `LobbyConfig.servers[0].host` and `LobbyReferralConfig.host` before running your
> own instance.

### Changed — documentation

- **`moshpit/ARENAS.md`** — new. Full walkthrough for placing an arena's markers.
- **`README.md`** — the `/arena` syntax was wrong (`/arena <id> set spawn:1`; the
  real form is `/arena loc set <id> spawn:1`). Corrected, worlds section rewritten.
- **`lobby/DEPLOY.md`** — documents the environment variables.
- **`lobby/unported/`** — deleted three superseded leaderboard files; the directory
  contradicted its own README and `DEPLOY.md`.

### Verified clean

Checked and found nothing wrong, recorded so it is not re-checked:

- Asset references in both packs, cross-referenced against vanilla `Assets.zip` —
  **0 broken** out of ~600 paths.
- `.lang` keys — 14 defined, 14 used, none missing.
- No single file exceeds GitHub's 50 MB warning threshold.
