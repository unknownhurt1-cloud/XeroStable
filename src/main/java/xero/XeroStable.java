package xero;

import net.citizensnpcs.api.event.NPCDeathEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import java.util.*;

public final class XeroStable extends JavaPlugin implements Listener {
    static final String[] ORBITALS = {"nuke", "stab", "cannon", "arrow", "wither", "wolf", "windcharge", "warden", "pearl"};
    final Map<UUID, String> armyOf = new HashMap<>(), shape = new HashMap<>();
    final Map<UUID, Integer> size = new HashMap<>();
    final Set<String> guards = new HashSet<>();
    private final Map<UUID, BukkitTask> mining = new HashMap<>();
    private final Map<UUID, Integer> tickets = new LinkedHashMap<>();
    private final Map<UUID, Set<UUID>> missionEnemies = new HashMap<>();
    private final Map<UUID, String> missionReward = new HashMap<>();
    private int nextTicket = 1, serving = 0;
    private boolean lobbyFilled;
    Bots bots;

    @Override public void onEnable() {
        saveDefaultConfig();
        bots = new Bots(this);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, bots::tick, 20, 5);
        getServer().getScheduler().runTaskTimer(this, this::serve, 200, 200);
    }
    @Override public void onDisable() { if (bots != null) bots.destroyAll(); }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) return true;
        if (!p.hasPermission("xero.use") && !p.isOp()) { p.sendMessage("Operators only."); return true; }
        switch (c.getName()) {
            case "xero" -> {
                if (a.length == 2 && a[0].equalsIgnoreCase("nullskin")) {   // /xero nullskin <username>
                    getConfig().set("armies.null_army.skin", a[1]);
                    getConfig().set("armies.null_army.skin-value", "");
                    saveConfig();
                    p.sendMessage("Null bots will use the skin of " + a[1] + ". Spawn them again.");
                } else Menu.open(this, p, "Home");
            }
            case "line" -> {
                int n = 1;
                try { if (a.length > 0) n = Integer.parseInt(a[0]); } catch (NumberFormatException ignored) { }
                bots.line(p, Math.max(1, Math.min(10, n)));
            }
            case "follow" -> {
                bots.formation.remove(p.getUniqueId());
                boolean stop = a.length > 0 && a[0].equalsIgnoreCase("stop");   // /follow stop: stay where you are
                mine(p).forEach(b -> {
                    b.follow = !stop; b.enemy = null; b.target = null;
                    b.npc.getNavigator().cancelNavigation();
                });
            }
            case "fight" -> {
                if (a.length == 0) { p.sendMessage("/fight <army|stop>: " + getConfig().getConfigurationSection("armies").getKeys(false)); break; }
                if (a[0].equals("stop")) { bots.all.values().forEach(b -> { b.enemy = null; b.target = null; b.npc.getNavigator().cancelNavigation(); }); break; }
                if (!getConfig().contains("armies." + a[0]) || a[0].equals(armyOf.get(p.getUniqueId()))) { p.sendMessage("Pick a different army."); break; }
                if (bots.all.values().stream().noneMatch(b -> b.army.equals(a[0]))) {
                    int count = mine(p).size();
                    for (int i = 0; i < count; i++)
                        bots.spawn(bots.name(a[0]), a[0], i % 2 == 0 ? "sword" : "axe", null, false,
                                p.getLocation().add(i % 20 - 10, 0, 20 + i / 20));
                }
                String own = armyOf.get(p.getUniqueId());
                bots.formation.remove(p.getUniqueId());
                mine(p).forEach(b -> { b.follow = false; b.enemy = a[0]; });
                bots.all.values().stream().filter(b -> b.army.equals(a[0])).forEach(b -> b.enemy = own);
            }
        }
        return true;
    }

    private List<Bot> mine(Player p) {
        return bots.all.values().stream().filter(b -> p.getUniqueId().equals(b.owner) && !b.guard).toList();
    }

    Material wool(String army) {
        return Material.valueOf(getConfig().getString("armies." + army + ".color", "WHITE") + "_WOOL");
    }

    private ItemStack tagged(Material m, String key, String value, String name) {
        ItemStack i = new ItemStack(m);
        var meta = i.getItemMeta();
        meta.displayName(Component.text(name));
        meta.getPersistentDataContainer().set(new NamespacedKey(this, key), PersistentDataType.STRING, value);
        i.setItemMeta(meta);
        return i;
    }
    private String tag(ItemStack i, String key) {
        return i == null || !i.hasItemMeta() ? null
                : i.getItemMeta().getPersistentDataContainer().get(new NamespacedKey(this, key), PersistentDataType.STRING);
    }
    ItemStack orbital(String type) {
        ItemStack i = tagged(Material.FISHING_ROD, "orbital", type, type + " orbital");
        Damageable d = (Damageable) i.getItemMeta();
        d.setDamage(Material.FISHING_ROD.getMaxDurability() - 1);
        i.setItemMeta(d);
        return i;
    }
    ItemStack totem() { return tagged(Material.TOTEM_OF_UNDYING, "totem", "null", "Totem of Null"); }

    private ItemStack kitItem(ItemStack i, String kit) {
        var meta = i.getItemMeta();
        meta.getPersistentDataContainer().set(new NamespacedKey(this, "kit"), PersistentDataType.STRING, kit);
        i.setItemMeta(meta);
        return i;
    }

    void giveKit(Player p, String kit) {
        var inv = p.getInventory();
        for (int slot = 0; slot < inv.getSize(); slot++)          // take away the previous kit (armor and offhand too)
            if (tag(inv.getItem(slot), "kit") != null) inv.setItem(slot, null);
        List<ItemStack> old = new ArrayList<>(Arrays.asList(inv.getArmorContents()));
        old.add(inv.getItemInOffHand());
        inv.setHelmet(kitItem(Bots.armor(Material.NETHERITE_HELMET), kit));        // worn straight away
        inv.setChestplate(kitItem(Bots.armor(Material.NETHERITE_CHESTPLATE), kit));
        inv.setLeggings(kitItem(Bots.armor(Material.NETHERITE_LEGGINGS), kit));
        inv.setBoots(kitItem(Bots.armor(Material.NETHERITE_BOOTS), kit));
        String army = armyOf.get(p.getUniqueId());
        inv.setItemInOffHand(kitItem(army == null ? Bots.enchant(new ItemStack(Material.SHIELD)) : bots.shield(army), kit));
        List<ItemStack> items = new ArrayList<>(bots.kit(kit));
        items.add(Bots.enchant(new ItemStack(Material.NETHERITE_PICKAXE)));
        if (items.stream().anyMatch(i -> i.getType() == Material.BOW)) items.add(new ItemStack(Material.ARROW));
        items.forEach(i -> kitItem(i, kit));                       // mark them so the next kit can remove them
        for (ItemStack i : old) if (i != null && !i.getType().isAir()) items.add(i);   // keep what you had on
        inv.addItem(items.toArray(new ItemStack[0])).values()
                .forEach(i -> p.getWorld().dropItem(p.getLocation(), i));
    }

    // ---------- worlds, maps, guards, missions ----------
    private static final class Flat extends ChunkGenerator {
        private final Material floor, roof;
        Flat(Material floor, Material roof) { this.floor = floor; this.roof = roof; }
        @Override public void generateNoise(WorldInfo w, Random r, int x, int z, ChunkData d) {
            d.setRegion(0, 60, 0, 16, 64, 16, floor);
            if (roof != null) d.setRegion(0, 100, 0, 16, 104, 16, roof);
        }
    }
    private World world(String id, Material floor, Material roof) {
        World w = Bukkit.getWorld(id);
        if (w != null) return w;
        WorldCreator c = new WorldCreator(id);
        if (!new java.io.File(Bukkit.getWorldContainer(), id).isDirectory()) c.generator(new Flat(floor, roof));
        return c.createWorld();
    }
    Location mapSpawn(String id) {
        boolean real = new java.io.File(Bukkit.getWorldContainer(), id).isDirectory();
        World w = world(id, Material.STONE_BRICKS, null);
        return real ? w.getSpawnLocation() : new Location(w, 0.5, 64, 0.5);
    }
    void enterMap(Player p, String id) { p.closeInventory(); p.teleport(mapSpawn(id)); }

    private final Map<String, BukkitTask> guardTasks = new HashMap<>();

    void setGuards(String map, boolean on) {
        BukkitTask old = guardTasks.remove(map);
        if (old != null) old.cancel();
        String tagName = "guard_" + map;
        bots.all.values().removeIf(b -> {
            if (b.guard && b.npc.data().get("map", "").equals(tagName)) { b.npc.destroy(); return true; }
            return false;
        });
        if (!on) { guards.remove(map); return; }
        guards.add(map);
        String army = getConfig().getString("maps." + map + ".army");
        Location s = mapSpawn(map);
        int total = Math.min(1000, getConfig().getInt("maps." + map + ".guard-count", 8));
        int[] i = {0};
        guardTasks.put(map, getServer().getScheduler().runTaskTimer(this, () -> {
            for (int n = 0; n < 4 && i[0] < total; n++, i[0]++) {
                double angle = i[0] * 2 * Math.PI / 32, radius = 12 + 3 * (i[0] / 32);   // rings of 32
                bots.spawn(bots.name(army), army, i[0] % 2 == 0 ? "sword" : "axe", null, true,
                        s.clone().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius))
                        .npc.data().set("map", tagName);
            }
            if (i[0] >= total) guardTasks.remove(map).cancel();
        }, 1, 2));
    }

    void mission(Player p, String id) {
        String base = "missions." + id + ".";
        p.closeInventory();
        Location s = mapSpawn(getConfig().getString(base + "map"));
        p.teleport(s);
        String enemy = getConfig().getString(base + "enemy");
        Set<UUID> set = new HashSet<>();
        for (int i = 0; i < getConfig().getInt(base + "count"); i++) {
            Bot b = bots.spawn(bots.name(enemy), enemy, "sword", null, false, s.clone().add(i - 4, 0, 18));
            b.target = p;
            set.add(b.npc.getUniqueId());
        }
        missionEnemies.put(p.getUniqueId(), set);
        missionReward.put(p.getUniqueId(), getConfig().getString(base + "reward", ""));
        p.sendMessage("Mission: " + getConfig().getString(base + "name") + ". Defeat every guard to escape.");
    }

    // ---------- events ----------
    // Map setting: explosions can be stopped from breaking blocks
    @EventHandler void boom(EntityExplodeEvent e) {
        if (!getConfig().getBoolean("maps." + e.getLocation().getWorld().getName() + ".explosions", true)) e.blockList().clear();
    }

    @EventHandler void swap(PlayerSwapHandItemsEvent e) {   // Sneak + swap-hands opens the menu; the key alone swaps as normal
        if (e.getPlayer().isSneaking() && e.getPlayer().isOp()) { e.setCancelled(true); Menu.open(this, e.getPlayer(), "Home"); }
    }

    @EventHandler void dead(NPCDeathEvent e) {
        e.getDrops().clear();
        UUID id = e.getNPC().getUniqueId();
        if (bots.all.remove(id) == null) return;
        getServer().getScheduler().runTask(this, () -> e.getNPC().destroy());
        missionEnemies.entrySet().removeIf(m -> {
            if (!m.getValue().remove(id) || !m.getValue().isEmpty()) return false;
            Player p = Bukkit.getPlayer(m.getKey());
            if (p != null) {
                if ("totem".equals(missionReward.get(m.getKey()))) p.getInventory().addItem(totem());
                p.sendMessage("Mission complete!");
            }
            return true;
        });
    }

    @EventHandler(ignoreCancelled = true) void damage(EntityDamageByEntityEvent e) {
        Entity src = e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Entity s ? s : e.getDamager();
        Bot a = bots.of(src), v = bots.of(e.getEntity());
        if (a != null && v != null && a.army.equals(v.army)) { e.setCancelled(true); return; }
        if (src instanceof Player p && a == null && v != null && p.getUniqueId().equals(v.owner)) return;   // you can hit your own bots; they do not hit back
        if (v != null && a == null && src instanceof LivingEntity l) v.target = l;
        // your army defends you and attacks what you hit
        if (src instanceof Player p && a == null && e.getEntity() instanceof LivingEntity l) mine(p).forEach(b -> b.target = l);
        if (e.getEntity() instanceof Player p && v == null && src instanceof LivingEntity l) mine(p).forEach(b -> b.target = l);
    }

    @EventHandler(ignoreCancelled = true) void pop(EntityResurrectEvent e) {
        var eq = e.getEntity().getEquipment();
        if (eq == null || (tag(eq.getItemInMainHand(), "totem") == null && tag(eq.getItemInOffHand(), "totem") == null)) return;
        for (Player p : Bukkit.getOnlinePlayers())
            p.playSound(p.getLocation(), getConfig().getString("death-sound"), 2f, 0.7f);
        List<Bot> nulls = bots.all.values().stream().filter(b -> b.army.equals("null_army")).toList();
        nulls.forEach(b -> { b.frozen = true; b.npc.getNavigator().cancelNavigation(); if (b.body() != null) b.body().setGravity(false); });
        getServer().getScheduler().runTaskLater(this, () -> nulls.forEach(b -> {
            if (b.body() == null) return;
            Location l = b.body().getLocation();
            l.setY(l.getWorld().getMinHeight() - 20);
            b.npc.teleport(l, PlayerTeleportEvent.TeleportCause.PLUGIN);
        }), 60);
        getServer().getScheduler().runTaskLater(this, () -> nulls.forEach(b -> {
            bots.all.remove(b.npc.getUniqueId()); b.npc.destroy(); }), 100);
    }

    // Bedrock: netherite pickaxe, 2 minutes of holding left click
    @EventHandler void mine(BlockDamageEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        if (b.getType() != Material.BEDROCK || b.getWorld().getEnvironment() == World.Environment.THE_END
                || e.getItemInHand().getType() != Material.NETHERITE_PICKAXE) return;
        stopMining(p);
        int total = getConfig().getInt("bedrock-ticks");
        int[] t = {0};
        mining.put(p.getUniqueId(), getServer().getScheduler().runTaskTimer(this, () -> {
            t[0] += 4;
            if (!p.isOnline() || b.getType() != Material.BEDROCK || p.getInventory().getItemInMainHand().getType() != Material.NETHERITE_PICKAXE
                    || !b.equals(p.getTargetBlockExact(6))) { stopMining(p); return; }
            p.sendBlockDamage(b.getLocation(), Math.min(1f, t[0] / (float) total), p.getEntityId() + 100000);
            if (t[0] >= total) { b.breakNaturally(); stopMining(p); }
        }, 4, 4));
    }
    @EventHandler void abort(BlockDamageAbortEvent e) { stopMining(e.getPlayer()); }
    private void stopMining(Player p) {
        BukkitTask t = mining.remove(p.getUniqueId());
        if (t != null) t.cancel();
    }

    // Fall through broken bedrock in the overworld or nether to reach the underworld
    @EventHandler void fall(PlayerMoveEvent e) {
        World w = e.getPlayer().getWorld();
        if (e.getTo().getY() >= w.getMinHeight() - 3 || bots.of(e.getPlayer()) != null || w.getName().startsWith("xero_")
                || w.getEnvironment() == World.Environment.THE_END) return;
        World u = world("xero_underworld", Material.DEEPSLATE_TILES, Material.BLACKSTONE);
        u.setTime(18000);
        e.getPlayer().setFallDistance(0);
        e.getPlayer().teleport(new Location(u, e.getTo().getX(), 64, e.getTo().getZ()));
    }

    // ---------- End waiting room ----------
    @EventHandler void portal(PlayerPortalEvent e) {
        if (e.getCause() != PlayerTeleportEvent.TeleportCause.END_PORTAL || bots.of(e.getPlayer()) != null
                || e.getFrom().getWorld().getEnvironment() == World.Environment.THE_END) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (tickets.containsKey(p.getUniqueId())) return;
        int n = nextTicket++;
        tickets.put(p.getUniqueId(), n);
        getServer().getScheduler().runTask(this, () -> {
            Location l = new Location(world("xero_lobby", Material.QUARTZ_BLOCK, null), 0.5, 64, 0.5);
            p.teleport(l);
            p.getInventory().addItem(tagged(Material.PAPER, "ticket", "" + n, "Ticket #" + n));
            p.sendMessage("Take a seat. Your ticket is #" + n);
            if (!lobbyFilled) {
                lobbyFilled = true;
                String[] names = {"Waiting_Steve", "QueueGuy", "Ticketless", "Patient_Pete", "Line_Larry", "AFK_Andy"};
                for (int i = 0; i < names.length; i++)
                    bots.spawn(names[i], "parrot", "sword", null, false, l.clone().add(i * 2 - 5, 0, 5));
            }
        });
    }
    private void serve() {
        if (serving >= nextTicket - 1) return;
        serving++;
        tickets.entrySet().removeIf(t -> {
            Player p = Bukkit.getPlayer(t.getKey());
            if (p == null || t.getValue() > serving) return p == null;
            World end = Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == World.Environment.THE_END).findFirst().orElse(null);
            if (end == null) return false;
            for (int x = 98; x <= 102; x++) for (int z = -2; z <= 2; z++) end.getBlockAt(x, 48, z).setType(Material.OBSIDIAN);
            p.sendMessage("Now serving #" + serving);
            p.teleport(new Location(end, 100.5, 49, 0.5));
            return true;
        });
    }

    // ---------- orbitals ----------
    private final Set<UUID> noFall = new HashSet<>();   // wolves and wardens dropped from the sky

    @EventHandler void use(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick()) return;
        String type = tag(e.getItem(), "orbital");
        if (type == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        Block hit = p.getTargetBlockExact(200);
        if (hit == null && !type.equals("windcharge")) { p.sendMessage("Aim at a block."); return; }
        Location target = type.equals("windcharge") ? p.getLocation() : hit.getLocation().add(0.5, 1, 0.5);
        e.getItem().setAmount(0);
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_BREAK, 1, 1);
        // warning beam, then the shot
        target.getWorld().playSound(target, Sound.BLOCK_BEACON_ACTIVATE, 4, 1.5f);
        for (int y = 0; y < 60; y++) target.getWorld().spawnParticle(Particle.END_ROD, target.clone().add(0, y, 0), 3, 0.1, 0.3, 0.1, 0);
        getServer().getScheduler().runTaskLater(this, () -> fire(p, type, target), 20);
    }

    private void tnt(Location l, int fuse) {
        TNTPrimed t = l.getWorld().spawn(l, TNTPrimed.class);
        t.setFuseTicks(fuse);
        t.setVelocity(new org.bukkit.util.Vector());
    }

    private Location around(Location t, double spread, double height) {
        return t.clone().add(Math.random() * spread * 2 - spread, height + Math.random() * 4, Math.random() * spread * 2 - spread);
    }

    private void fire(Player p, String type, Location t) {
        World w = t.getWorld();
        var down = new org.bukkit.util.Vector(0, -1, 0);
        List<LivingEntity> victims = w.getNearbyLivingEntities(t, 30).stream()
                .filter(v -> v != p && !(v instanceof Wolf) && !(v instanceof Warden))
                .filter(v -> bots.of(v) == null || !p.getUniqueId().equals(bots.of(v).owner)).toList();
        switch (type) {
            case "nuke" -> {   // one centre TNT and six rings, all dropping together
                tnt(t.clone().add(0, 45, 0), 75);
                for (int ring = 1; ring <= 6; ring++)
                    for (int i = 0; i < ring * 8; i++) {
                        double a = 2 * Math.PI * i / (ring * 8);
                        tnt(t.clone().add(Math.cos(a) * ring * 5, 45, Math.sin(a) * ring * 5), 75);
                    }
            }
            case "stab" -> stab(t);
            case "cannon" -> cannon(p, t);
            case "arrow" -> { for (int i = 0; i < 300; i++) w.spawnArrow(around(t, 10, 30), down, 2.5f, 2f).setShooter(p); }
            case "wither" -> { for (int i = 0; i < 40; i++) w.spawn(around(t, 10, 25), WitherSkull.class).setDirection(down); }
            case "wolf" -> {   // 100 armoured wolves with strength and speed
                for (int i = 0; i < 100; i++) {
                    Wolf wolf = w.spawn(around(t, 9, 25), Wolf.class);
                    wolf.setOwner(p);
                    wolf.getEquipment().setItem(org.bukkit.inventory.EquipmentSlot.BODY, new ItemStack(Material.WOLF_ARMOR));
                    wolf.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, PotionEffect.INFINITE_DURATION, 1));
                    wolf.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, PotionEffect.INFINITE_DURATION, 1));
                    noFall.add(wolf.getUniqueId());
                    if (!victims.isEmpty()) wolf.setTarget(victims.get(i % victims.size()));
                }
            }
            case "windcharge" -> {   // waves of wind charges falling in rings around you
                for (int wave = 0; wave < 4; wave++)
                    getServer().getScheduler().runTaskLater(this, () -> {
                        for (int radius : new int[]{5, 8, 11})
                            for (int i = 0; i < radius * 8; i++) {
                                double a = 2 * Math.PI * i / (radius * 8);
                                w.spawn(p.getLocation().add(Math.cos(a) * radius, 14, Math.sin(a) * radius), WindCharge.class)
                                        .setVelocity(new org.bukkit.util.Vector(0, -1.2, 0));
                            }
                    }, wave * 8L);
            }
            case "warden" -> {
                for (int i = 0; i < 20; i++) {   // 20 wardens falling from high in the sky
                    Warden warden = w.spawn(around(t, 10, 40), Warden.class);
                    noFall.add(warden.getUniqueId());
                    if (!victims.isEmpty()) warden.setAnger(victims.get(i % victims.size()), 150);
                }
            }
            case "pearl" -> {   // pearls rain down; a Null bot appears where each one lands
                for (int i = 0; i < 40; i++) {
                    EnderPearl pearl = w.spawn(around(t, 14, 25 + Math.random() * 25), EnderPearl.class);
                    pearl.getPersistentDataContainer().set(new NamespacedKey(this, "nullpearl"),
                            PersistentDataType.STRING, p.getUniqueId().toString());
                    pearl.setVelocity(down.clone().multiply(0.4));
                }
            }
        }
    }

    /** The strike cannon drops TNT in the shape switched on in Orbital Settings, turned to face you. */
    private void cannon(Player p, Location t) {
        String s = shape.get(p.getUniqueId());
        if (s == null) {   // no shape switched on: one tight cluster
            for (int i = 0; i < 12; i++) tnt(t.clone().add(0, 30 + i, 0), 62);
            return;
        }
        var forward = p.getLocation().getDirection().setY(0).normalize();
        var right = new org.bukkit.util.Vector(-forward.getZ(), 0, forward.getX());
        for (int i = 0; i < 100; i++) {
            double a = 2 * Math.PI * i / 100, x, y;   // y points away from you
            switch (s) {
                case "heart" -> { x = 16 * Math.pow(Math.sin(a), 3); y = 13 * Math.cos(a) - 5 * Math.cos(2 * a) - 2 * Math.cos(3 * a) - Math.cos(4 * a); }
                case "square" -> { double k = 14 / Math.max(Math.abs(Math.cos(a)), Math.abs(Math.sin(a))); x = k * Math.cos(a); y = k * Math.sin(a); }
                case "star" -> { double r = 12 + 6 * Math.cos(5 * a); x = r * Math.sin(a); y = r * Math.cos(a); }
                default -> { x = 15 * Math.cos(a); y = 15 * Math.sin(a); }
            }
            tnt(t.clone().add(right.clone().multiply(x)).add(forward.clone().multiply(y)).add(0, 30, 0), 62);
        }
    }

    /** A tall column of TNT falls from the sky, then explodes all the way from the surface down to bedrock. */
    private void stab(Location t) {
        World w = t.getWorld();
        List<TNTPrimed> falling = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            TNTPrimed bomb = w.spawn(t.clone().add(0, 40 + i, 0), TNTPrimed.class);
            bomb.setVelocity(new org.bukkit.util.Vector());
            bomb.setFuseTicks(400);
            falling.add(bomb);
        }
        new org.bukkit.scheduler.BukkitRunnable() {
            int ticks;
            double y = Double.NaN;   // set once the column has landed
            public void run() {
                if (Double.isNaN(y)) {
                    TNTPrimed first = falling.get(0);
                    if (++ticks < 150 && first.isValid() && !first.isOnGround() && first.getLocation().getY() > t.getY() + 0.5) return;
                    falling.forEach(Entity::remove);
                    y = t.getY();
                    double depth = t.getY() - w.getMinHeight();
                    Location middle = t.clone().subtract(0, depth / 2, 0);
                    w.getNearbyLivingEntities(middle, 4, depth / 2 + 4, 4).forEach(v -> v.damage(200));   // deadly direct hit
                }
                boolean breaks = getConfig().getBoolean("maps." + w.getName() + ".explosions", true);
                for (int n = 0; n < 6 && y > w.getMinHeight(); n++, y -= 2) {
                    Location l = t.clone();
                    l.setY(y);
                    w.createExplosion(l, 6f, false, breaks);
                }
                if (y <= w.getMinHeight()) cancel();
            }
        }.runTaskTimer(this, 1, 1);
    }

    @EventHandler void pearlLands(ProjectileHitEvent e) {
        if (!(e.getEntity() instanceof EnderPearl pearl)) return;
        String owner = pearl.getPersistentDataContainer().get(new NamespacedKey(this, "nullpearl"), PersistentDataType.STRING);
        if (owner == null) return;
        e.setCancelled(true);
        Location at = pearl.getLocation();
        if (e.getHitBlock() != null) at = e.getHitBlock().getLocation().add(0.5, 1, 0.5);
        pearl.remove();
        if (bots.all.size() >= 1000) return;
        at.getWorld().spawnParticle(Particle.PORTAL, at, 40, 0.3, 0.8, 0.3);
        Bot bot = bots.spawn(bots.name("null_army"), "null_army", Math.random() < 0.5 ? "sword" : "mace",
                UUID.fromString(owner), false, at);
        at.getWorld().getNearbyLivingEntities(at, 25).stream()
                .filter(v -> !v.getUniqueId().toString().equals(owner) && bots.of(v) == null && !(v instanceof Wolf))
                .findFirst().ifPresent(v -> bot.target = v);
    }

    @EventHandler void softLanding(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && noFall.contains(e.getEntity().getUniqueId())) e.setCancelled(true);
    }
}
