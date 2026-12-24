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
        String prefix = plugin.getConfig().getString("armies." + army + ".prefix", army);
        Location origin = p.getLocation();
        new BukkitRunnable() {
            int i;
            public void run() {
                for (int n = 0; n < 5 && i < size; n++, i++) {
                    String[] m = i < members.size() ? members.get(i).split(":")
                            : new String[]{prefix + "_" + i, i % 4 == 0 ? "mace" : i % 4 == 1 ? "axe" : i % 4 == 2 ? "cart" : "sword"};
                    spawn(m[0], army, m[1], p.getUniqueId(), false,
                            origin.clone().add(i % 20 - 10, 0, 2 + i / 20)).follow = true;
                }
                if (i >= size || !p.isOnline()) cancel();
            }
        }.runTaskTimer(plugin, 1, 2);
    }

    ItemStack shield(String army) {
        ItemStack s = new ItemStack(Material.SHIELD);
        ShieldMeta m = (ShieldMeta) s.getItemMeta();
        m.setBaseColor(DyeColor.valueOf(plugin.getConfig().getString("armies." + army + ".color", "WHITE")));
        s.setItemMeta(m);
        return s;
    }

    List<ItemStack> kit(String name) {
        List<ItemStack> out = new ArrayList<>();
        for (String s : plugin.getConfig().getStringList("kits." + name)) {
            Material m = Material.matchMaterial(s);
            if (m != null) out.add(new ItemStack(m, m.getMaxStackSize() == 1 ? 1 : 16));
        }
        return out;
    }

    static ItemStack armor(Material m) {
        ItemStack i = new ItemStack(m);
        i.addUnsafeEnchantment(Enchantment.PROTECTION, 4);
        return i;
    }

    private void equip(Bot b) {
        Equipment e = b.npc.getOrAddTrait(Equipment.class);
        List<ItemStack> k = kit(b.kit);
        if (!k.isEmpty()) e.set(Equipment.EquipmentSlot.HAND, k.get(0));
        e.set(Equipment.EquipmentSlot.OFF_HAND, shield(b.army));
        e.set(Equipment.EquipmentSlot.HELMET, armor(Material.NETHERITE_HELMET));
        e.set(Equipment.EquipmentSlot.CHESTPLATE, armor(Material.NETHERITE_CHESTPLATE));
        e.set(Equipment.EquipmentSlot.LEGGINGS, armor(Material.NETHERITE_LEGGINGS));
        e.set(Equipment.EquipmentSlot.BOOTS, armor(Material.NETHERITE_BOOTS));
    }

    private void hold(Bot b, Material m) {
        b.npc.getOrAddTrait(Equipment.class).set(Equipment.EquipmentSlot.HAND, new ItemStack(m));
    }

    void clear(UUID owner) {
        all.values().removeIf(b -> {
            if (!Objects.equals(b.owner, owner) || b.guard) return false;
            b.npc.destroy(); return true;
        });
    }

    void destroyAll() { all.values().forEach(b -> b.npc.destroy()); all.clear(); }

    void line(Player p, int rows) {
        List<Bot> mine = all.values().stream().filter(b -> p.getUniqueId().equals(b.owner) && !b.guard).toList();
        if (mine.isEmpty()) return;
        int perRow = (mine.size() + rows - 1) / rows;
        var back = p.getLocation().getDirection().setY(0).normalize().multiply(-1);
        var side = new org.bukkit.util.Vector(-back.getZ(), 0, back.getX());
        for (int i = 0; i < mine.size(); i++) {
            Bot b = mine.get(i);
            b.follow = false; b.target = null; b.enemy = null;
            b.npc.getNavigator().cancelNavigation();
            Location l = p.getLocation().add(back.clone().multiply(3 + 2 * (i / perRow)))
                    .add(side.clone().multiply(i % perRow - (perRow - 1) / 2.0));
            b.npc.teleport(l, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
        }
    }

    void tick() {
        Map<String, List<LivingEntity>> byArmy = new HashMap<>();
        for (Bot b : all.values()) if (b.body() != null) byArmy.computeIfAbsent(b.army, k -> new ArrayList<>()).add(b.body());
        for (Bot b : new ArrayList<>(all.values())) {
            LivingEntity me = b.body();
            if (me == null || b.frozen) continue;
            if (b.cooldown > 0) b.cooldown--;
            if (b.healCooldown > 0) b.healCooldown--;
            if (b.target != null && (b.target.isDead() || !b.target.isValid() || b.target.getWorld() != me.getWorld())) b.target = null;
            if (b.target == null && b.enemy != null) b.target = nearest(me, byArmy.getOrDefault(b.enemy, List.of()));
            if (b.target == null && b.guard) b.target = nearest(me, me.getWorld().getPlayers().stream()
                    .filter(p -> of(p) == null && p.getGameMode() == GameMode.SURVIVAL
                            && !b.army.equals(plugin.armyOf.get(p.getUniqueId()))
                            && p.getLocation().distanceSquared(me.getLocation()) < 256)
                    .map(p -> (LivingEntity) p).toList());
            if (b.target != null) fight(b, me, b.target);
            else if (b.follow && b.owner != null) {
                Player p = Bukkit.getPlayer(b.owner);
                if (p == null) continue;
                if (p.getWorld() != me.getWorld() || p.getLocation().distanceSquared(me.getLocation()) > 900)
                    b.npc.teleport(p.getLocation(), org.bukkit.event.player.PlayerTeleportEvent.TeleportCause.PLUGIN);
                else if (p.getLocation().distanceSquared(me.getLocation()) > 16) b.npc.getNavigator().setTarget(p, false);
            }
        }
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

    private void fight(Bot b, LivingEntity me, LivingEntity t) {
        b.npc.getNavigator().setTarget(t, true);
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
