# A mob farm the helper can build

Written December 2, 2026, for Minecraft Java 26.3 on Paper (build 273 in the lab).

## The short story

The simplest mob farm that works today needs no water, no redstone, and no design work from a model. The helper knows one fixed blueprint and builds it block by block, the way a player would.

It is a cobblestone tower about 33 blocks tall. On top is a dark corridor, one block wide and two high, running 10 blocks out each way. Monsters spawn in the dark. In the middle of the corridor is a hole covered by an open trapdoor. Mobs treat an open trapdoor as solid floor, so they walk onto it and fall 29 blocks down a shaft. The fall kills them, witches included, and their drops land in a hopper that empties into a chest at the foot. The farm only runs while a player waits by the chest.

To build it the helper climbs a pillar up the inside of the shaft, laying the walls around itself a ring at a time. At the top it walks out along each arm, laying the corridor ahead of it. Then it digs back down the pillar and gets those blocks back. On the way down it covers the hole with the trapdoor. Last, it walks out the gap at the bottom and closes it with the chest.

It costs 435 cobblestone (30 of those come back if it has a pickaxe), 2 wooden trapdoors, a hopper (5 iron), and a chest. With the materials in hand, the build takes about a minute and a half.

## Zoom in

### How to ask for it

- `!mobfarm` in chat, or `/minegoon mobfarm` from the console (`farm` tends crops). If materials are missing, the helper lists them. Otherwise it builds on the nearest open, level ground within 12 blocks of where it stands.
- In a mission, the `build_mob_farm` tool does the same. Its description gives the model the bill, so the model fetches the materials with `get_items` first.
- Code: `trips/MobFarm.java` holds the blueprint and the build order. `trips/FarmBuilder.java` finds a site and carries out the order. `Placer.put` places one block of a given state. `Mover.pillar` jumps and places a block underfoot.

### Why this shape, checked against 26.3

The spawning rules have not changed since 1.18. In 26.3 the spawn lists moved into an environment attribute, but the rules are the same:

- Monsters spawn only where the block light is 0, at least 24 blocks from every player, and not inside a fluid.
- A mob that no player has come within 32 blocks of for 5 seconds stops wandering. After 30 seconds it may despawn.
- So every corridor cell has to be between 24 and 32 blocks from the spot where the player waits. With the floor at 29 and arms of 10, the farthest cell is 31.7 blocks away. Longer arms would leave mobs standing still at the ends.
- Fall damage is the fall height minus 3. A 29-block fall does 26 damage, which kills a witch (26 health). A test at a floor height of 28 left a witch alive on the hopper.
- The corridor is 1 wide so spiders (1.4 wide) and endermen (2.9 tall) cannot spawn in it, and so the arms meet in a straight line. An earlier plus-shaped corridor let mobs cut across the corner of the hole without falling.
- The roof's top surface is 33 blocks above the player, outside the 32-block range, so mobs that spawn on it at night despawn by themselves. No torches are needed.
- Two floor blocks beside the hole keep sky light out of the middle of the corridor.

The trapdoor trick was checked in the decompiled 26.3 server. An air cell over any trapdoor gets the path type `ON_TOP_OF_TRAPDOOR`, which costs nothing, so a zombie, skeleton, creeper, or witch paths over it like floor.

### What the test proves

`MobFarmTest` replays the build order on a world that holds only the farm's ground blocks. It checks:

- Every block goes into an empty cell, within reach (4.5 blocks from the eyes), outside the body, and next to a block already there.
- Every climb has headroom, every step has a floor, and every drop lands on the pillar.
- The finished farm has no pillar left, a clear shaft from the trapdoor to the hopper, a corridor closed on every side, and every corridor cell inside the 24 to 32 block band.

### Lab results

All of these ran on a flat world: plains, normal difficulty, with the helper as the only player.

| Test | Result |
| --- | --- |
| Helper builds it in survival from `!farm` | Done in 93 seconds. All 30 pillar blocks came back. The trapdoors, hopper and chest all face the right way, and the shaft is empty. |
| 8 zombies placed in the corridor, 2 minutes | 6 fell and died, and the chest held 7 rotten flesh. The other 2 were still wandering at the far ends. |
| Witch dropped at floor height 28 / 29 | Survived at 28, died at 29. |
| Helper-built farm, 3 in-game days, helper waiting at the chest | 6 rotten flesh, 3 bones, 3 arrows, 7 gunpowder, 7 redstone, 2 sticks: about 10 to 12 mobs. |

### Limits

- It is slow, about 3 to 4 mobs per in-game day in the lab. Each spawn attempt picks a random height between the world's floor and the top of the column, so only about 1 attempt in 160 over the corridor lands at its height. At night the open ground around the player also fills the monster cap. A faster farm needs the player waiting high in the air, away from the ground, which is a bigger build.
- Someone has to wait by the chest, within 32 blocks of the corridor. If the player wanders off, the farm stops.
- The waiting spot is out in the open. In the lab, a creeper blew up the chest twice before the helper was made safe. A player waiting there should wall themselves in.
- The farm always faces the same way: the corridor runs east to west and the chest is on the north side.
