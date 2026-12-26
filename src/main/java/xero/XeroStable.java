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
import org.bukkit.scheduler.BukkitTask;
import java.util.*;

public final class XeroStable extends JavaPlugin implements Listener {
    static final String[] ORBITALS = {"nuke", "stab", "cannon", "wolf", "windcharge", "warden", "pearl"};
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
            case "xero" -> Menu.open(this, p, "Home");
            case "line" -> {
                int n = 1;
                try { if (a.length > 0) n = Integer.parseInt(a[0]); } catch (NumberFormatException ignored) { }
                bots.line(p, Math.max(1, Math.min(10, n)));
            }
            case "follow" -> {
                bots.formation.remove(p.getUniqueId());
                mine(p).forEach(b -> { b.follow = true; b.enemy = null; b.target = null; });
            }
            case "fight" -> {
                if (a.length == 0) { p.sendMessage("/fight <army|stop>: " + getConfig().getConfigurationSection("armies").getKeys(false)); break; }
                if (a[0].equals("stop")) { bots.all.values().forEach(b -> { b.enemy = null; b.target = null; b.npc.getNavigator().cancelNavigation(); }); break; }
                if (!getConfig().contains("armies." + a[0]) || a[0].equals(armyOf.get(p.getUniqueId()))) { p.sendMessage("Pick a different army."); break; }
                if (bots.all.values().stream().noneMatch(b -> b.army.equals(a[0]))) {
                    int count = mine(p).size();
                    for (int i = 0; i < count; i++)
                        bots.spawn(a[0] + "_" + i, a[0], i % 2 == 0 ? "sword" : "axe", null, false,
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

    void giveKit(Player p, String kit) {
        p.getInventory().addItem(bots.kit(kit).toArray(new ItemStack[0]));
        p.getInventory().addItem(Bots.armor(Material.NETHERITE_HELMET), Bots.armor(Material.NETHERITE_CHESTPLATE),
                Bots.armor(Material.NETHERITE_LEGGINGS), Bots.armor(Material.NETHERITE_BOOTS),
                new ItemStack(Material.NETHERITE_PICKAXE));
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
                bots.spawn(army + "_G" + i[0], army, i[0] % 2 == 0 ? "sword" : "axe", null, true,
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
            Bot b = bots.spawn(enemy + "_M" + i, enemy, "sword", null, false, s.clone().add(i - 4, 0, 18));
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

    @EventHandler void swap(PlayerSwapHandItemsEvent e) {   // swap-hands key (bind it to X) opens the menu
        if (e.getPlayer().isOp()) { e.setCancelled(true); Menu.open(this, e.getPlayer(), "Home"); }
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
    @EventHandler void use(PlayerInteractEvent e) {
        if (!e.getAction().isRightClick()) return;
        String type = tag(e.getItem(), "orbital");
        if (type == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        Block hit = p.getTargetBlockExact(150);
        if (hit == null) { p.sendMessage("Aim at a block."); return; }
        e.getItem().setAmount(0);
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_BREAK, 1, 1);
        fire(p, type, hit.getLocation().add(0.5, 1, 0.5));
    }

    private void tnt(Location l, int fuse) { l.getWorld().spawn(l, TNTPrimed.class).setFuseTicks(fuse); }

    private void fire(Player p, String type, Location t) {
        World w = t.getWorld();
        switch (type) {
            case "nuke" -> {
                for (int ring = 0; ring <= 5; ring++)
                    for (int i = 0; i < Math.max(1, ring * 10); i++) {
                        double a = 2 * Math.PI * i / Math.max(1, ring * 10);
                        tnt(t.clone().add(Math.cos(a) * ring * 5, 30, Math.sin(a) * ring * 5), 60);
                    }
            }
            case "stab" -> { for (double y = t.getY(); y > Math.max(w.getMinHeight(), t.getY() - 80); y -= 3) { Location l = t.clone(); l.setY(y); tnt(l, 20); } }
            case "cannon" -> {
                String s = shape.getOrDefault(p.getUniqueId(), "circle");
                for (int i = 0; i < 80; i++) {
                    double a = 2 * Math.PI * i / 80, x, z;
                    switch (s) {
                        case "heart" -> { x = 16 * Math.pow(Math.sin(a), 3); z = -(13 * Math.cos(a) - 5 * Math.cos(2 * a) - 2 * Math.cos(3 * a) - Math.cos(4 * a)); }
                        case "square" -> { double k = 14 / Math.max(Math.abs(Math.cos(a)), Math.abs(Math.sin(a))); x = k * Math.cos(a); z = k * Math.sin(a); }
                        case "star" -> { double r = 12 + 6 * Math.cos(5 * a); x = r * Math.cos(a); z = r * Math.sin(a); }
                        default -> { x = 15 * Math.cos(a); z = 15 * Math.sin(a); }
                    }
                    tnt(t.clone().add(x, 30, z), 60);
                }
            }
            case "wolf" -> {
                for (int i = 0; i < 30; i++) {
                    Wolf wolf = w.spawn(t.clone().add(Math.random() * 8 - 4, 1, Math.random() * 8 - 4), Wolf.class);
                    wolf.setOwner(p);
                    w.getNearbyLivingEntities(t, 20).stream().filter(v -> v != p && !(v instanceof Wolf)).findAny().ifPresent(wolf::setTarget);
                }
            }
            case "windcharge" -> { for (int i = 0; i < 60; i++) w.spawn(t.clone().add(Math.random() * 10 - 5, 15 + Math.random() * 5, Math.random() * 10 - 5), WindCharge.class)
                    .setVelocity(new org.bukkit.util.Vector(0, -1.5, 0)); }
            case "warden" -> { for (int i = 0; i < 5; i++) w.spawn(t.clone().add(i * 2 - 4, 0, 0), Warden.class); }
            case "pearl" -> {   // drops your army on the target
                mine(p).forEach(b -> b.npc.teleport(t.clone().add(Math.random() * 10 - 5, 0, Math.random() * 10 - 5), PlayerTeleportEvent.TeleportCause.PLUGIN));
                p.teleport(t.clone().setDirection(p.getLocation().getDirection()));
            }
        }
    }
}
