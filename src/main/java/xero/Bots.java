package xero;

import net.citizensnpcs.api.CitizensAPI;
import net.citizensnpcs.api.npc.*;
import net.citizensnpcs.api.npc.NPC;
import net.citizensnpcs.api.trait.trait.Equipment;
import net.citizensnpcs.trait.SkinTrait;
import org.bukkit.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.entity.minecart.ExplosiveMinecart;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.scheduler.BukkitRunnable;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class Bots {
    private final XeroStable plugin;
    private final NPCRegistry registry = CitizensAPI.createAnonymousNPCRegistry(new MemoryNPCDataStore());
    final Map<UUID, Bot> all = new LinkedHashMap<>();   // keyed by NPC id
    Bots(XeroStable p) { plugin = p; }

    private static final String[] WORDS = {"Nova","River","Frost","Hawk","Blizzard","Zodiac","Moth","Abyss","Astral","Fuel",
            "Night","Cheat","Ember","Wolf","Vortex","Lunar","Pixel","Raven","Toxic","Drift","Echo","Flux","Venom","Comet",
            "Static","Orbit","Shade","Crystal","Rogue","Tempo","Viper","Haze"};
    private static final Set<String> PLACEHOLDERS = Set.of("Cinder_Captain", "Law_Captain", "Mafia_Boss", "Null_Leader");
    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_";

    /** Null bots get random strings; everyone else gets a gamer-style username (16 characters at most). */
    String name(String army) {
        var random = ThreadLocalRandom.current();
        if (army.equals("null_army")) {
            StringBuilder out = new StringBuilder();
            for (int i = random.nextInt(8, 13); i > 0; i--) out.append(LETTERS.charAt(random.nextInt(LETTERS.length())));
            return out.toString();
        }
        String one = WORDS[random.nextInt(WORDS.length)], two = WORDS[random.nextInt(WORDS.length)];
        String low = one.toLowerCase();
        int number = random.nextInt(10, 100);
        String out = switch (random.nextInt(9)) {
            case 0 -> one + two;
            case 1 -> one + "x" + two + "Vx";
            case 2 -> low + two.toLowerCase() + number;
            case 3 -> "x" + one + two + "x";
            case 4 -> one + "_" + two.toLowerCase();
            case 5 -> "its" + one + number;
            case 6 -> low + "MC" + number;
            case 7 -> "Not" + one;
            default -> low + "_" + number;
        };
        return out.length() > 16 ? out.substring(0, 16) : out;   // Minecraft names are at most 16 characters
    }

    Bot of(Entity e) {
        NPC n = e == null ? null : registry.getNPC(e);
        return n == null ? null : all.get(n.getUniqueId());
    }

    Bot spawn(String name, String army, String kit, UUID owner, boolean guard, Location at) {
        NPC npc = registry.createNPC(EntityType.PLAYER, name);
        var c = plugin.getConfig();
        String base = "armies." + army + ".";
        String value = c.getString(base + "skin-value", ""), sig = c.getString(base + "skin-signature", "");
        String skin = c.getString(base + "skin", "");
        if (!value.isEmpty()) npc.getOrAddTrait(SkinTrait.class).setSkinPersistent(army, sig, value);
        else if (!skin.isEmpty()) npc.getOrAddTrait(SkinTrait.class).setSkinName(skin);
        npc.setProtected(false);
        npc.spawn(at);
        Bot b = new Bot(npc, army, kit, owner, guard);
        all.put(npc.getUniqueId(), b);
        equip(b);
        return b;
    }

    /** Spawns in small batches so large armies do not freeze the server in one tick. */
    void army(Player p, String army, int size) {
        clear(p.getUniqueId());
        List<String> members = plugin.getConfig().getStringList("armies." + army + ".members");
        Location origin = p.getLocation();
        new BukkitRunnable() {
            int i;
            public void run() {
                for (int n = 0; n < 5 && i < size; n++, i++) {
                    String[] m = i < members.size() ? members.get(i).split(":")
                            : new String[]{name(army), i % 4 == 0 ? "mace" : i % 4 == 1 ? "axe" : i % 4 == 2 ? "cart" : "sword"};
                    if (PLACEHOLDERS.contains(m[0])) m[0] = name(army);
                    spawn(m[0], army, m[1], p.getUniqueId(), false,
                            origin.clone().add(i % 20 - 10, 0, 2 + i / 20)).follow = true;
                }
                if (i >= size || !p.isOnline()) cancel();
            }
        }.runTaskTimer(plugin, 1, 2);
    }

    /** Gives any piece of gear a set of strong enchantments. */
    static ItemStack enchant(ItemStack i) {
        String type = i.getType().name();
        if (type.endsWith("_SWORD")) add(i, Enchantment.SHARPNESS, 5, Enchantment.SMITE, 5, Enchantment.BANE_OF_ARTHROPODS, 5,
                Enchantment.FIRE_ASPECT, 2, Enchantment.KNOCKBACK, 2, Enchantment.SWEEPING_EDGE, 3, Enchantment.LOOTING, 3);
        else if (type.endsWith("_PICKAXE")) add(i, Enchantment.EFFICIENCY, 5, Enchantment.FORTUNE, 3, Enchantment.SHARPNESS, 5);
        else if (type.endsWith("_AXE")) add(i, Enchantment.SHARPNESS, 5, Enchantment.SMITE, 5, Enchantment.EFFICIENCY, 5,
                Enchantment.FORTUNE, 3, Enchantment.FIRE_ASPECT, 2);
        else if (type.equals("MACE")) add(i, Enchantment.DENSITY, 5, Enchantment.BREACH, 4, Enchantment.WIND_BURST, 3,
                Enchantment.SMITE, 5, Enchantment.FIRE_ASPECT, 2);
        else if (type.equals("BOW")) add(i, Enchantment.POWER, 5, Enchantment.PUNCH, 2, Enchantment.FLAME, 1,
                Enchantment.INFINITY, 1);
        else if (type.endsWith("_HELMET")) { protect(i); add(i, Enchantment.RESPIRATION, 3, Enchantment.AQUA_AFFINITY, 1); }
        else if (type.endsWith("_CHESTPLATE")) protect(i);
        else if (type.endsWith("_LEGGINGS")) { protect(i); add(i, Enchantment.SWIFT_SNEAK, 3); }
        else if (type.endsWith("_BOOTS")) { protect(i); add(i, Enchantment.FEATHER_FALLING, 4, Enchantment.DEPTH_STRIDER, 3,
                Enchantment.SOUL_SPEED, 3); }
        else if (!type.equals("SHIELD")) return i;
        add(i, Enchantment.UNBREAKING, 3, Enchantment.MENDING, 1);
        return i;
    }
    private static void protect(ItemStack i) {
        add(i, Enchantment.PROTECTION, 4, Enchantment.BLAST_PROTECTION, 4, Enchantment.FIRE_PROTECTION, 4,
                Enchantment.PROJECTILE_PROTECTION, 4, Enchantment.THORNS, 3);
    }
    private static void add(ItemStack i, Object... pairs) {
        for (int n = 0; n < pairs.length; n += 2) i.addUnsafeEnchantment((Enchantment) pairs[n], (Integer) pairs[n + 1]);
    }

    ItemStack shield(String army) {
        ItemStack s = new ItemStack(Material.SHIELD);
        ShieldMeta m = (ShieldMeta) s.getItemMeta();
        m.setBaseColor(DyeColor.valueOf(plugin.getConfig().getString("armies." + army + ".color", "WHITE")));
        s.setItemMeta(m);
        return enchant(s);
    }

    List<ItemStack> kit(String name) {
        List<ItemStack> out = new ArrayList<>();
        for (String s : plugin.getConfig().getStringList("kits." + name)) {
            Material m = Material.matchMaterial(s);
            if (m != null) out.add(enchant(new ItemStack(m, m.getMaxStackSize() == 1 ? 1 : 16)));
        }
        return out;
    }

    static ItemStack armor(Material m) {
        return enchant(new ItemStack(m));
    }

    private static ItemStack black(Material m) {
        ItemStack i = armor(m);
        var meta = (org.bukkit.inventory.meta.LeatherArmorMeta) i.getItemMeta();
        meta.setColor(Color.BLACK);
        i.setItemMeta(meta);
        return i;
    }

    private void equip(Bot b) {
        Equipment e = b.npc.getOrAddTrait(Equipment.class);
        List<ItemStack> k = kit(b.kit);
        if (!k.isEmpty()) e.set(Equipment.EquipmentSlot.HAND, k.get(0));
        e.set(Equipment.EquipmentSlot.OFF_HAND, shield(b.army));
        if (b.army.equals("null_army")) {
            e.set(Equipment.EquipmentSlot.CHESTPLATE, black(Material.LEATHER_CHESTPLATE));
            e.set(Equipment.EquipmentSlot.LEGGINGS, black(Material.LEATHER_LEGGINGS));
            e.set(Equipment.EquipmentSlot.BOOTS, black(Material.LEATHER_BOOTS));
            return;
        }
        e.set(Equipment.EquipmentSlot.HELMET, armor(Material.NETHERITE_HELMET));
        e.set(Equipment.EquipmentSlot.CHESTPLATE, armor(Material.NETHERITE_CHESTPLATE));
        e.set(Equipment.EquipmentSlot.LEGGINGS, armor(Material.NETHERITE_LEGGINGS));
        e.set(Equipment.EquipmentSlot.BOOTS, armor(Material.NETHERITE_BOOTS));
    }

    private void hold(Bot b, Material m) {
        b.npc.getOrAddTrait(Equipment.class).set(Equipment.EquipmentSlot.HAND, enchant(new ItemStack(m)));
    }

    void clear(UUID owner) {
        all.values().removeIf(b -> {
            if (!Objects.equals(b.owner, owner) || b.guard) return false;
            b.npc.destroy(); return true;
        });
    }

    void destroyAll() { all.values().forEach(b -> b.npc.destroy()); all.clear(); }

    final Map<UUID, Integer> formation = new HashMap<>();   // owner -> number of lines

    void line(Player p, int rows) {
        formation.put(p.getUniqueId(), rows);
        for (Bot b : all.values()) {
            if (!p.getUniqueId().equals(b.owner) || b.guard) continue;
            b.follow = false; b.target = null; b.enemy = null;
            b.npc.getNavigator().cancelNavigation();
        }
        arrange(p, rows, true);
    }

    /** Puts the owner's bots in lines behind them; runs again and again so the lines move with the player. */
    private void arrange(Player p, int rows, boolean snap) {
        List<Bot> mine = all.values().stream()
                .filter(b -> p.getUniqueId().equals(b.owner) && !b.guard && b.body() != null).toList();
        if (mine.isEmpty()) return;
        int perRow = (mine.size() + rows - 1) / rows;
        Location base = p.getLocation();
        base.setPitch(0);
        var back = base.getDirection().setY(0).normalize().multiply(-1);
        var side = new org.bukkit.util.Vector(-back.getZ(), 0, back.getX());
        for (int i = 0; i < mine.size(); i++) {
            Bot b = mine.get(i);
            if (b.target != null || b.frozen) continue;
            int inRow = Math.min(perRow, mine.size() - (i / perRow) * perRow);
            Location spot = base.clone().add(back.clone().multiply(3 + 2 * (i / perRow)))
                    .add(side.clone().multiply((i % perRow - (inRow - 1) / 2.0) * 1.5));
            Location now = b.body().getLocation();
            double d = now.getWorld() == spot.getWorld() ? now.distanceSquared(spot) : Double.MAX_VALUE;
            if (snap || d > 144 || (mine.size() > 60 && d > 0.5))
                b.npc.teleport(spot, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
            else if (d > 1) b.npc.getNavigator().setTarget(spot);
            else {
                if (b.npc.getNavigator().isNavigating()) b.npc.getNavigator().cancelNavigation();
                b.npc.faceLocation(spot.clone().add(back.clone().multiply(-5)).add(0, 1.6, 0));
            }
        }
    }

    private int cursor;

    void tick() {
        formation.forEach((id, rows) -> {
            Player owner = Bukkit.getPlayer(id);
            if (owner != null) arrange(owner, rows, false);
        });
        Map<String, List<LivingEntity>> byArmy = new HashMap<>();
        for (Bot b : all.values()) if (b.body() != null) byArmy.computeIfAbsent(b.army, k -> new ArrayList<>()).add(b.body());
        List<Bot> list = new ArrayList<>(all.values());
        int budget = Math.min(60, list.size());   // take turns thinking
        for (int k = 0; k < budget; k++) {
            cursor = (cursor + 1) % list.size();
            Bot b = list.get(cursor);
            LivingEntity me = b.body();
            if (me == null || b.frozen) continue;
            me.setCollidable(false);
            if (!b.follow && me.getWorld().getPlayers().stream()
                    .noneMatch(p -> of(p) == null && p.getLocation().distanceSquared(me.getLocation()) < 2304)) {
                if (b.npc.getNavigator().isNavigating()) b.npc.getNavigator().cancelNavigation();
                continue;   // nobody within 48 blocks: sleep
            }
            if (b.cooldown > 0) b.cooldown--;
            if (b.healCooldown > 0) b.healCooldown--;
            if (b.target != null && (b.target.isDead() || !b.target.isValid() || b.target.getWorld() != me.getWorld())) b.target = null;
            if (b.target == null && b.enemy != null) {
                List<LivingEntity> foes = new ArrayList<>(byArmy.getOrDefault(b.enemy, List.of()));
                if (b.owner == null) for (Player p : me.getWorld().getPlayers())   // enemy armies attack you too
                    if (of(p) == null && p.getGameMode() == GameMode.SURVIVAL && b.enemy.equals(plugin.armyOf.get(p.getUniqueId()))) foes.add(p);
                b.target = nearest(me, foes);
            }
            if (b.target == null && b.guard) b.target = nearest(me, me.getWorld().getPlayers().stream()
                    .filter(p -> of(p) == null && p.getGameMode() == GameMode.SURVIVAL
                            && !b.army.equals(plugin.armyOf.get(p.getUniqueId()))
                            && p.getLocation().distanceSquared(me.getLocation()) < 256)
                    .map(p -> (LivingEntity) p).toList());
            if (b.target instanceof Player victim && of(victim) == null
                    && (victim.getGameMode() == GameMode.CREATIVE || victim.getGameMode() == GameMode.SPECTATOR)) {
                b.target = null;
                b.npc.getNavigator().cancelNavigation();
            }
            if (b.target != null) fight(b, me, b.target);
            else if (b.follow && b.owner != null) {
                Player p = Bukkit.getPlayer(b.owner);
                if (p == null) continue;
                if (p.getWorld() != me.getWorld() || p.getLocation().distanceSquared(me.getLocation()) > 900)
                    b.npc.teleport(p.getLocation(), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
                else if (p.getLocation().distanceSquared(me.getLocation()) > 16) chase(b, p, false);
            }
        }
    }

    /** Only start a new path when the target changes: pathfinding is the costly part. */
    private void chase(Bot b, LivingEntity t, boolean attack) {
        var current = b.npc.getNavigator().getEntityTarget();
        if (current == null || current.getTarget() != t || current.isAggressive() != attack)
            b.npc.getNavigator().setTarget(t, attack);
    }

    private LivingEntity nearest(LivingEntity me, List<LivingEntity> list) {
        LivingEntity best = null; double d = Double.MAX_VALUE;
        for (LivingEntity e : list) {
            if (e.getWorld() != me.getWorld() || e.isDead()) continue;
            double x = e.getLocation().distanceSquared(me.getLocation());
            if (x < d) { d = x; best = e; }
        }
        return best;
    }

    private final Map<UUID, Location> lastSpot = new HashMap<>();

    /** Pillars up to a higher target; when stuck, digs through walls or bridges gaps. */
    private boolean build(Bot b, LivingEntity me, LivingEntity t) {
        Location now = me.getLocation(), goal = t.getLocation();
        Location last = lastSpot.put(b.npc.getUniqueId(), now);
        double dx = goal.getX() - now.getX(), dz = goal.getZ() - now.getZ(), flat = Math.hypot(dx, dz);
        if (goal.getY() - now.getY() > 2 && flat < 4) {
            var feet = now.getBlock();
            var above = feet.getRelative(0, 2, 0);
            if (!above.isPassable()) dig(b, me, above);
            else if (feet.isReplaceable() && !feet.getRelative(0, -1, 0).isPassable()) {
                b.npc.teleport(now.clone().add(0, 1.05, 0), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
                place(b, me, feet);
            }
            return true;
        }
        if (last == null || last.getWorld() != now.getWorld() || last.distanceSquared(now) > 0.25 || flat < 3) return false;
        var face = Math.abs(dx) > Math.abs(dz)
                ? (dx > 0 ? org.bukkit.block.BlockFace.EAST : org.bukkit.block.BlockFace.WEST)
                : (dz > 0 ? org.bukkit.block.BlockFace.SOUTH : org.bukkit.block.BlockFace.NORTH);
        var ahead = now.getBlock().getRelative(face);
        var head = ahead.getRelative(0, 1, 0);
        var floor = ahead.getRelative(0, -1, 0);
        if (!head.isPassable()) dig(b, me, head);
        else if (!ahead.isPassable()) dig(b, me, ahead);
        else if (floor.isReplaceable()) place(b, me, floor);
        else return false;
        return true;
    }

    private void dig(Bot b, LivingEntity me, org.bukkit.block.Block block) {
        float hardness = block.getType().getHardness();
        if (hardness < 0 || hardness >= 50 || block.getState() instanceof InventoryHolder) return;   // no bedrock, obsidian, chests
        hold(b, Material.NETHERITE_PICKAXE);
        me.swingMainHand();
        block.getWorld().playEffect(block.getLocation(), Effect.STEP_SOUND, block.getType());
        block.setType(Material.AIR);
    }

    private void place(Bot b, LivingEntity me, org.bukkit.block.Block block) {
        hold(b, Material.COBBLESTONE);
        me.swingMainHand();
        block.setType(Material.COBBLESTONE);
        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_STONE_PLACE, 1, 1);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {   // bot blocks vanish after 30 seconds
            if (block.getType() == Material.COBBLESTONE) block.setType(Material.AIR);
        }, 600);
    }

    private void fight(Bot b, LivingEntity me, LivingEntity t) {
        chase(b, t, true);
        if (plugin.getConfig().getBoolean("bot-building", true) && build(b, me, t)) return;
        if (me.getLocation().getBlock().getType() == Material.COBWEB) me.getLocation().getBlock().setType(Material.AIR);
        double d = me.getLocation().distance(t.getLocation());
        var max = me.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        if (me.getHealth() < max / 2 && b.healCooldown == 0) {           // eat a gapple
            me.setHealth(Math.min(max, me.getHealth() + 8));
            me.getWorld().playSound(me, Sound.ENTITY_PLAYER_BURP, 1, 1);
            b.healCooldown = 40;
            return;
        }
        if (d > 3 && d < 8) me.startUsingItem(EquipmentSlot.OFF_HAND); else me.clearActiveItem();
        if (b.cooldown > 0) return;
        List<String> kit = plugin.getConfig().getStringList("kits." + b.kit);
        Material weapon = kit.isEmpty() ? null : Material.matchMaterial(kit.get(0));
        if (d < 4 && weapon != null) hold(b, weapon);
        int r = ThreadLocalRandom.current().nextInt(100);
        if (d > 16 && kit.contains("ENDER_PEARL")) {
            var pearl = me.launchProjectile(EnderPearl.class);
            pearl.setVelocity(t.getLocation().toVector().subtract(me.getLocation().toVector()).normalize().multiply(1.6).setY(0.4));
            b.cooldown = 24;
        } else if (d < 4 && kit.contains("MACE") && plugin.getConfig().getBoolean("stun-slam")) {
            if (t instanceof Player p && p.isBlocking()) { hold(b, Material.NETHERITE_AXE); p.setCooldown(Material.SHIELD, 100); p.clearActiveItem(); }
            me.setVelocity(new org.bukkit.util.Vector(0, 1.1, 0));
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (b.body() == null || t.isDead() || t.getWorld() != me.getWorld()) return;
                hold(b, Material.MACE);
                if (me.getLocation().distanceSquared(t.getLocation()) < 16) {
                    t.damage(12, me);
                    t.getWorld().playSound(t, Sound.ITEM_MACE_SMASH_AIR, 1, 1);
                }
            }, 14);
            b.cooldown = 30;
        } else if (d > 4 && d < 10 && kit.contains("TNT_MINECART") && r < 30) {
            Location l = t.getLocation();
            if (!l.getBlock().getType().isAir() || !l.getBlock().getRelative(0, -1, 0).getType().isSolid()) return;
            l.getBlock().setType(Material.RAIL);
            ExplosiveMinecart cart = l.getWorld().spawn(l, ExplosiveMinecart.class);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (cart.isValid()) cart.explode();
                if (l.getBlock().getType() == Material.RAIL) l.getBlock().setType(Material.AIR);
            }, 10);
            b.cooldown = 40;
        } else if (d < 4 && kit.contains("COBWEB") && r < 15 && t.getLocation().getBlock().getType().isAir()) {
            var block = t.getLocation().getBlock();
            block.setType(Material.COBWEB);
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (block.getType() == Material.COBWEB) block.setType(Material.AIR); }, 100);
            b.cooldown = 30;
        }
    }
}
