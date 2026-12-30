# PVE: the crashed ship

A wave-based dungeon crawl. An alien ship comes down; players fight outside it,
break in, and descend through it to the thing that was flying it.

Status: **design only.** No code written. Decisions below are settled unless
marked OPEN.

---

## 0. Where it runs

**Its own instance, reached from a "PVE" button in the lobby — separate from
the moshpit entirely.**

The lobby's server selector is already built for this. `LobbyConfig.servers` is
a list of `LobbyServerEntry(id, name, description, host, port, icon)` with a
`serverById` lookup, currently holding one entry — `moshpit`, labelled "PVP".
Adding PVE is one more entry:

```kotlin
LobbyServerEntry(
    id = "pve",
    name = "PVE",
    description = "The Crash  ·  wave survival",
    port = 5525,
    icon = "Images/....png"
)
```

Handoff is native: `PlayerRef.referToServer(host, port)` sends a referral packet
and the client reconnects. No proxy, no coordinator.

### Why a separate instance rather than a world inside moshpit

It removes the run-length ceiling. A long PVE run inside the moshpit instance
would sit awkwardly beside the vote rotation; on its own instance there is no
rotation to block, so a run can take as long as the design wants. That is the
whole reason the question of run length stops being a constraint below.

The alternative — one instance, two worlds, routed by referral payload — is
possible (the referral carries up to 4KB) but worse here: `LobbyConfig` already
warns that payload passes through the client and must be HMAC-signed, and it
would couple PVE's lifecycle to moshpit's process.

### What it costs

- A third AMP instance on its own port, kept on the **same Hytale version** as
  the other two. Update 8 changed the protocol; a version-mismatched third
  instance is a third way for players to be unable to connect.
- A third Gradle module (`pve/`) alongside `core`, `moshpit`, `lobby`, with its
  own jar and asset pack, and a third entry in the release checklist.
- **Progression splits.** `UserStore` writes `spellshot/users.json` relative to
  the server's working directory, so a separate instance means separate levels,
  prestige and stats. A player's PVP level would not exist in PVE.

### Progression is split — settled

PVE keeps its own progression. The PVE instance writes its own
`spellshot/users.json` and knows nothing about PVP levels. This costs no code:
it is what happens by default once the instance is separate.

**Operational trap.** Do not copy moshpit's `spellshot/` directory onto the PVE
instance to "give players their levels". That forks every player's record into
two divergent files that can never be reconciled, and it is the same class of
mistake as hand-copying `MiniGameArenaResource.json` onto a running server. The
PVE instance should start with no progression directory and build its own. The
release checklist's existing "do NOT upload `spellshot/`" rule now covers three
instances, not two.

**What a PVE level is for** is the question splitting raises. In PVP, level
gates weapons through `LoadoutService`. In PVE, zones grant weapons, so level
gates nothing — PVE XP would be a number that climbs and does nothing.

**Long term: PVE level unlocks starting sets.** Rank up and you begin a run
with a different kit than the M1911. Records and levels are not alternatives —
records are what players *see* (furthest zone, best wave, fastest clear, served
through the existing `LeaderboardSnapshot` / Redis / lobby path), level is what
*spends*.

**The guardrail, which is hard to retrofit: unlock sidegrades, not upgrades.**

The mode's core progression beat is the zone grant — pushing deeper to earn new
weapons. If a veteran starts zone 0 holding something that outclasses the zone 2
reward, that beat is dead for exactly the players who have played most, and the
difficulty curve has to be rebuilt around who is in the lobby. Starting sets
should change *how* you open a run, not how strong you open it:

- a shotgun start instead of a sidearm start — different range profile, same tier
- more starting ammo rather than a better gun
- a utility slot: one grenade, a revive charge, a brief shield on wave 1
- **skins and titles, which cost nothing to balance**

### Skins are already built

This is the cheapest reward in the project and most of it exists. There is a
`SkinProvider` interface with two implementations — `PermissionSkinsProvider`
and `ProgressionSkinProvider` — and the progression one already grants skins by
level:

```kotlin
val skins = itemProgression.skins.filter {
    level >= it.requiredLevel && prestige >= it.requiredPrestige
}
```

**No skins ship.** The five that used to (AR14 Blossom, M1911 Phoenix, Revolver
Gold, Thompson Scorching Sun, an unnamed Tomy one) were upstream Everlands art
and have been deleted. The system that grants them is ours and remains intact.

A skin is a small asset: a `Texture`, an `Icon`, `IconProperties` for the
loadout render, and a `Parent` naming the base weapon. Both skin providers
default to an empty list, so adding one is art plus a config entry.

So PVE skin unlocks need **no new system** — a PVE-side `SkinProvider` reading
PVE level, pointed at PVE-flavoured skins. The art is the whole job.

Skins are also the one reward that survives the sidegrade rule intact: a gold
Remington is a flex with no balance consequence whatsoever, which makes it the
right thing to hang the deepest ranks on. Alien-tech weapon finishes earned from
the ship fit the fiction and give the hextech palette somewhere new to go.

**The strongest option for a mode that wants to be hard: unlock difficulty, not
power.** Rank gates access to harder run tiers — longer, denser, nastier variant
stats — with their own leaderboards. Progression then buys *more challenge*,
which is the one reward that cannot trivialise the content it unlocks. Worth
designing toward even if the first version ships with none of it.

None of this is near-term. It needs the mode to exist and be fun first, and a
level curve tuned against real run times rather than guesses.

---

## 1. Parties

**You party up in the lobby. One member joins PVE and the whole party is taken
with them.**

Nothing like this exists yet. It is the largest single piece of new work in the
design, and almost none of the difficulty is in the party itself -- grouping
players in one server is easy. The difficulty is that **party state has to
survive crossing to another server.**

Three routes, in order of preference:

1. **Redis.** Already a dependency: `RedisClient` and `LeaderboardSnapshot`
   publish from moshpit and are read by the lobby, so both instances already
   talk through it. The lobby writes the party, refers every member, and the PVE
   instance reads it back by player UUID. No trust problem, no payload limit,
   and parties survive a reconnect. Cost: PVE now hard-depends on Redis being
   up, where today a Redis outage only costs the leaderboard -- see the
   `Redis publish failed` warning in the local log for what that looks like.
2. **Referral payload.** `referToServer` carries up to 4KB. `LobbyConfig`
   already warns this passes through the client and must be HMAC-signed, so it
   is workable but it is a security surface, and a tampered payload means a
   forged party.
3. **PVE-side grouping only.** No lobby parties; players who arrive together
   group up in PVE. Much less work and no cross-server state, but it does not
   do what was asked.

Redis is the right answer, and it is worth noting that it also unlocks the
shared-progression option that was closed off earlier.

The party also has to decide things the referral does not:

- **Who can start a run, and what happens to members still loading.** A referral
  is per-player and they will not all land at once.
- **Capacity.** If PVE runs are capped, a party of six cannot half-enter.
- **What happens on disconnect mid-run** -- rejoin into the running session, or
  lost until it ends.

OPEN: party size cap.

Parties gate three other features, which is why they sit this high in the doc:
the revive window needs to know who your party is, spectate-on-timeout needs
somebody to watch, and "whole party down ends the run" needs a party to count.
The prototype treats everyone present as one implicit party, which is enough to
build and test all three.

Parties are explicitly **not** in the prototype. The prototype is waves on a
flat world with whoever is standing there; parties are a lobby feature plus
cross-instance state and should be built once the mode is proven fun.

---

## 2. The shape of a run

Sequential zones, each gated behind the last. Clearing a zone's waves opens the
next and moves everyone forward; you do not go back.

| Zone | Where | Waves | Opens |
|---|---|---|---|
| 0 | Crash site, outside the hull | 1–3 | the airlock |
| 1 | Airlock / entry bay | 4–6 | the hold |
| 2 | Cargo hold | 7–9 | the core |
| 3 | Reactor core | 10–12 | the boss door |
| 4 | Bridge | boss | run ends |

A run is **finite**. It ends at the boss, win or lose.

On its own instance there is no rotation to block, so run length is a design
choice rather than a constraint — the table above is a starting point, not a
ceiling. If a run should be an hour, add zones. The honest limit is how long a
party will stay: a wipe at wave 14 of 15 with no progress kept is the kind of
thing that makes people stop queueing, which is an argument for either a
mid-run checkpoint or for keeping the first version short enough to finish.

OPEN: run length. Five zones as written is roughly 45–60 minutes. Build the
vertical slice first and time a single zone before committing to a number —
three waves will take as long as they take, and everything else multiplies out
from that measurement.

Endless-after-boss and cross-run meta progression are both still open as
*additions*, and both are cheaper once the mode exists on its own instance.
Neither should be designed before a single zone is proven fun.

### What sequential costs, and the mitigation

Zombies' tension comes from *spatial choice* — spending points to open a door,
trading safety for room to kite, and retreating to ground you know. Sealing
zones behind the party removes that: each zone is a closed box for its three
waves, so the only lever players have is positioning inside it.

So each zone has to be **big enough to move in** and have **more than one
defensible spot**. A corridor with one door is a shooting gallery. If a zone
plays flat in testing, the fix is the map, not the wave table.

OPEN: whether a wiped party restarts the run or restarts the zone. Zone restart
is kinder on a public server; full restart is the tenser read.

---

## 3. Weapons

Reaching a zone grants its weapons to everyone, free. No currency, no wall-buys.

| Zone | Granted |
|---|---|
| 0 | M1911, Combat Knife |
| 1 | Revolver, DoubleBarrel |
| 2 | Thompson, FAMP10 |
| 3 | AR14, Famas, Remington 870 |
| 4 | M40 |

Rationale: an economy is a whole subsystem — points, a wall-buy interaction, a
HUD element, balancing — and none of it exists today. Granting on entry gets
the "new zone, new toys" beat with no new systems, and the existing loadout UI
can show what the zone unlocked.

The progression here is **pacing**, not power: the player's reward for pushing
deeper is a different way to fight, so the roster should spread across
archetypes rather than climb a damage ladder. Sidearm, then shotgun/revolver,
then automatics, then rifles, then the sniper for the boss arena.

This does mean level-gating is bypassed inside PVE. A level 3 player holds an
AR14 in zone 3. That is fine and probably good — PVE is where new players learn
the guns — but it is a deliberate break from the loadout rules, not an oversight.

OPEN: do PVE kills award XP toward the normal progression? Leaning yes at a
reduced rate, so PVE is not the fastest path to prestige.

---

## 4. Enemies

Vanilla ships a Void/insectoid bestiary that already reads as alien, with
models, animations, combat actions and full audio. Nothing needs modelling.

Confirmed spawnable configs include `Crawler_Void`, `Larva_Void`, `Void_Eye`,
`Void_Spawn_Entombed`, `Void_Spectre_Static`, `Void_Tentacle_Manual`, the
`Scarak` family (`Scarak`, `Scarak_Seeker`, `Scarak_Defender`,
`Dungeon_Scarak_Louse`, `Dungeon_Scarak_Fighter`, `Dungeon_Scarak_Broodmother`)
and `Bear_Voidtaken`.

| Zone | Trash | Introduces |
|---|---|---|
| 0 | `Larva_Void`, `Dungeon_Scarak_Louse` | nothing — teach the loop |
| 1 | `Crawler_Void` | speed |
| 2 | `Scarak_Seeker`, `Scarak_Defender` | an armoured type that punishes the pistol |
| 3 | `Void_Spawn_Entombed`, `Void_Eye` | a ranged type, so cover matters |
| 4 | boss + adds | — |

**Boss: `Bear_Voidtaken`.** It already has charge, cone-slam, roar and tentacle
attacks with windups and VFX — a multi-phase fight mostly exists. Fallback:
`Dungeon_Scarak_Broodmother`.

Note that `Scarak_Boss`, `Void_Eye` and `Scarak` are **not** NPCs — they are
encounter/group configs (`NPCs`, `Groups`, `DeactivationDistance`). The
spawnable ones are the `Variant` configs. `Scarak_Louse` is a role fragment
(`IncludeRoles`) that vanilla nonetheless spawns by id, so it works.

### Scaling — settled

NPC stats are modifiable, so difficulty does not have to come from spawn counts
alone. A `Variant` config references a base NPC and overrides it:

```json
{
  "Type": "Variant",
  "Reference": "Crawler_Void",
  "Modify": {
    "MaxHealth": 140,
    "MaxSpeed": 1.35,
    "AbsoluteDetectionRange": 72,
    "LeashDistance": 512,
    "LeashTimer": 0
  }
}
```

`Modify` accepts at least `MaxHealth`, `MaxSpeed`, `ViewRange`, `ViewSector`,
`HearingRange`, `AbsoluteDetectionRange`, `AlertedRange`, `WanderRadius`,
`LeashDistance`, `HardLeashDistance`, `LeashTimer`, `_CombatConfig` and
`Appearance`.

So each wave tier is an asset: `Spellshot_Crawler_T1`, `_T2`, `_T3` and so on.
No code, no balance constants compiled into the jar, and tuning is a file edit
plus a restart.

**Leashing is the trap.** Vanilla NPCs leash back toward their spawn and give
up the chase. Left at defaults, aliens will disengage mid-wave and wander home,
which reads as broken AI rather than a design choice. Every PVE variant needs
`LeashDistance` and `LeashTimer` raised, and detection ranges set wide enough
that a wave actually commits to the players.

---

## 5. Map and markers

No engine change needed. Arena markers are already a free-form
`name -> Transform` map per arena, and the live world uses prefixes `spawn:`,
`team:`, `powerup:`, `hardpoint:` and `airstrike:`. PVE adds its own:

```
pve:zone0:player:1..8      where players start / respawn in that zone
pve:zone0:npc:1..6         wave spawn points for that zone
pve:zone0:door             the gate that opens on zone clear
pve:boss:spawn             boss spawn
pve:boss:add:1..4          adds during the fight
```

Placed with `/arena loc set` like every other marker, and exported through the
same `arena-markers.json` path the release checklist already describes. The
existing hard-won rule applies: **never hand-copy `MiniGameArenaResource.json`
onto a running server** — use `/arena import`.

NPC spawn points want to be out of line of sight where possible, so enemies
arrive rather than pop in.

---

## 6. Difficulty

The mode should be hard. Not hard as in "unfair spike at wave 9" — hard as in a
run is an achievement and most parties do not finish on their first night.

Where difficulty should come from, in order of preference:

1. **Enemy mix.** The sharpest difficulty lever is forcing players to switch
   targets and weapons: a fast type that closes distance, an armoured type that
   punishes chip damage, a ranged type that makes standing still lethal. A wave
   of forty identical crawlers is tedious, not hard.
2. **Pressure from more than one direction.** Multiple `pve:zoneN:npc` markers
   placed so a wave arrives from two or three sides. This is a map decision and
   it is worth more than any stat.
3. **Stat tiers**, via the variant mechanism above — health and speed climbing
   across a zone, reset slightly at each new zone so the fresh weapons feel like
   a real answer.
4. **Count**, last. It costs server performance and reads as padding.

What to avoid:

- **Damage inflation.** One-shot enemies produce frustration, not challenge, and
  in a shooter with no armour layer there is nothing to counterplay.
- **Health sponges.** With a fixed weapon pool per zone, raising health too far
  turns fights into ammo-drain rather than skill.
- **Difficulty from scarcity alone.** Ammo starvation punishes the weaker player
  hardest and encourages hiding.

Also worth tuning explicitly, because the defaults will be wrong:

- **Down/revive rather than instant elimination.** Keeps a wiped player in the
  run and makes the fight social, which is most of what makes Zombies work with
  friends. Needs a decision — see OPEN below.
- **Scaling by party size.** Four players should not face the same wave one does.
  Simplest is a multiplier on `CountRange`.
- **The breather between waves.** Short enough to stay tense, long enough to
  reposition. This is where `PveCountdown` earns its place.

### Death and revive -- settled

**You go down, not out. A party member has 20 seconds to revive you. If the
timer runs out you spectate your party; if there is no party left to watch, you
go back to the lobby.**

| situation | outcome |
|---|---|
| revived inside 20s | back in the fight |
| timer expires, party still alive | **spectate** |
| timer expires, solo | returned to the lobby |
| whole party down | run ends, everyone returned together |

Spectating is nearly free. `SpectatorManager` already exists for the elimination
mode: an object wrapping the engine's real `Spectating` component, with
`beginSpectating`, `retarget` on each death, and a release when the session
ends. The engine handles the body, collision, visibility and HUD. It should
move out of `minigame/elimination/` into the shared engine package, since it
will then have two callers and is not elimination-specific.

This is the classic co-op answer and it resolves the risk that straight
ejection carried: a player downed on wave 4 is a problem their friends can
solve, not an exit. It keeps the stakes -- a wipe is still a wipe, and dying
alone still ends your run -- while giving the party something to do about it.

Downed state needs deciding in detail, but the shape is standard: immobile or
crawling, no weapons, a visible timer, a revive that requires a party member to
stand near you for a few seconds rather than touch a key once. The revive
timer should pause or not while another player is actively reviving -- pick
one and be consistent.

Solo players have no revive. Down is death when there is nobody to come for
you, which is a real difficulty difference between solo and group play and
should be acknowledged in tuning rather than ignored.

The mechanism exists: `LobbyReferral` already refers players from moshpit back
to the lobby with `referToServer`, and the PVE instance does the same on death
instead of on `/lobby`.

This is the hardest of the three options and it suits a mode that wants to be
challenging -- it makes every wave matter and gives a run real stakes.

**Decide what ends the run.** If the last survivor keeps going alone, the mode
is unwinnable solo at depth and they are waiting to lose. Ending the run when
the whole party is down, and returning everyone together, reads better and
keeps a group on the same cadence.

OPEN: when the last standing player is downed, does the run end immediately for
everyone, or does their 20 seconds still run with nobody able to use it?

---

## 7. Code shape

A mode in this engine is a `Config` + a `Countdown` + a `MiniGame`, registered
through `MiniGameEngine.registerGame`, inheriting arena handling, spawn
strategies, the death/respawn/damage handlers, the loadout UI and
`PowerUpManager`.

```
pve/                  NEW gradle module, sibling of moshpit and lobby
  src/.../minigame/pve/
  PveConfig.kt        zones, wave tables, weapon grants, enemy pools
  PveCountdown.kt     between-wave breather, same pattern as the others
  PveMiniGame.kt      session: current zone, current wave, win/lose
  WaveSpawner.kt      NEW -- runs a wave's spawn interaction at each marker
  ZoneGate.kt         NEW -- opens the door, moves players, grants weapons
  PveBoss.kt          NEW -- boss phases
```

### Waves are assets, not code

Spawning does not need a new API. `SpawnNPC` is a registered vanilla
interaction type, used by 13 vanilla assets, with this shape:

```json
{
  "Type": "SpawnNPC",
  "SpawnChance": 1.0,
  "WeightedEntityIds": [
    { "Id": "Spellshot_Crawler_T2", "Weight": 150, "CountRange": [3, 6] },
    { "Id": "Spellshot_Seeker_T1",  "Weight": 40,  "CountRange": [1, 2] }
  ],
  "DistanceRange": [0.75, 1.5],
  "AllowMidAirSpawn": false,
  "RequireFullCubeClearance": false,
  "Effects": { "WorldSoundEventId": "SFX_Cocoon_Break" }
}
```

So a wave is a `SpawnNPC` interaction asset with a weighted pool and count
ranges, and `WaveSpawner` only has to execute it at the zone's npc markers.
We already built exactly that machinery for the R key: a custom interaction
resolving an asset by id and calling `InteractionContext.execute` on a
`RootInteraction`. The same pattern applies, so the wave table, the enemy mix
and the stat tiers are all editable without touching the jar.

### Wave completion -- settled

Both earlier unknowns are closed.

**Deaths are observable.** `MiniGameDeathHandler` already extends
`DeathSystems.OnDeathSystem`, and the only thing making it player-specific is
`getQuery()` returning `Player.getComponentType()`. An NPC death system is the
same class with a different query.

**Spawning returns a handle.** The NPC spawn call used by the vanilla
`/npc spawn` command has the shape

```
(Ref, NPCComponent, Store, int, Vector3dc, Rotation3fc, int, TriConsumer) -> Ref
```

so each spawned alien comes back as a `Ref`. That means a wave does not have to
count blindly: attach a `PveEnemyComponent` carrying the session and wave number
to every spawn, and have the death system query that component and decrement.
This is the same shape as `ThrowExplosiveComponent` and `ThrowExplosiveSystem`,
which already work.

Spawning directly also sidesteps a problem with the asset route: a `SpawnNPC`
interaction needs an `InteractionContext`, and a wave started from a command or
a timer has none. Keep the `SpawnNPC` assets as the data (pools, counts,
weights); drive them from code holding the refs.

`PowerUpManager` already exists and drops power-ups at markers — Zombies-style
drops are close to free.

**Removal is NOT a death.** Measured in game on 30 Dec: with one wave-4 crawler
still alive, `Store.removeEntity(ref, RemoveReason.REMOVE)` produced no death
event, no decrement and no wave clear. The entity simply vanished and the
counter stayed at 1 forever.

That is the right behaviour for a kill counter — you do not want a despawn to
read as a kill — but it means `PveSession` **cannot** rely on the death hook
alone to know a wave is finished. Anything that removes an enemy without killing
it strands the wave:

- an enemy wandering out of a loaded chunk
- a `DespawnComponent` timer expiring
- the session itself cleaning up on wipe or disconnect
- an engine-level removal, e.g. the "Exception while ticking entity
  interactions! Removing!" path that deleted every attacking alien until the
  Flogger relocation bug was fixed

So the session needs a second path: keep the spawned `Ref`s (the spawner already
hands them back through `onSpawned`), and on a timer sweep for refs where
`isValid` is false, decrementing those too. The spike's `/pve clear` learned this
the expensive way — it threw `IllegalStateException: Invalid entity reference!`
once per already-dead ref, because nothing prunes the list when an enemy dies.

A wave should therefore be considered cleared when **no live ref remains**, not
when the death count reaches the spawn count.

---

## 8. Build order

1. ~~**Spike:** a `SpawnNPC` asset fired by a command, spawning one tiered
   crawler that chases and attacks a player -- then find out whether its death
   is observable from the plugin.~~ **DONE 30 Dec.** `/pve spawn Crawler_Void 5`,
   killed, `wave 1 cleared` fired on the last death. Deaths are observable;
   removals are not (see section 7).

   Two things the spike taught that were not on anyone's list. The hostile
   faction is narrow: of ~30 vanilla attitude files exactly one, `Void.json`,
   lists `Player` as Hostile, so our aliens need their own attitude group
   modelled on it — a goblin with a melee weapon will simply ignore you. And a
   `HytaleLogger.atWarning()` call in `MiniGameDamageHandler` had been dead code
   since it was written, because nothing but a player had ever damaged a player;
   the shadowJar relocation of `com.google.common` rewrites Flogger's
   `LoggingApi` return type, so the first alien to land a hit triggered
   `NoSuchMethodError` inside a damage event and the engine deleted the attacker.
   It read in game as aliens despawning on contact.

2. **Vertical slice:** zone 0 only, three waves, win on clear, lose on wipe. No
   doors, no grants, no boss. Played until the loop feels right.

   Partly done: `/pve run <role> <waves>` chains waves with a 5s gap and a
   `3 + 2(n-1)` count curve, verified in game to 7 enemies on wave 3. What is
   still missing is the lose condition — nothing watches for a player wipe — and
   the whole thing lives in a debug command rather than a session.
3. Wave tables and scaling, once the scaling question above is answered.
4. Zone gating and weapon grants.
5. Boss.
6. The map itself, built against the marker conventions.
7. Stand up the third AMP instance and add the PVE entry to `LobbyConfig`.
   Last, deliberately: everything before this is testable with StartServer.bat
   on a single instance, and the lobby button is the cheapest part to add.

Steps 1–2 are the risky ones; after that it is content.

---

## 9. On originality

The premise is not new — wave survival against aliens in a crashed ship has
been made before, and the round structure is Zombies'. What is yours is the
combination: Zombies pacing, a hextech arsenal, Hytale's Void bestiary, and a
map you design around sequential descent. That is enough. The parts worth
protecting are the map and the feel of the guns, which is where the work
actually shows; the logline is not what makes a mode worth playing.
