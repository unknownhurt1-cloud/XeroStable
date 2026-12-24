package xero;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import java.util.*;
import java.util.function.Consumer;

final class Menu implements InventoryHolder {
    final Map<Integer, Consumer<Player>> actions = new HashMap<>();
    private final Inventory inv;
    private int next = 9;
    private Menu(String title) { inv = Bukkit.createInventory(this, 54, Component.text(title)); }
    public Inventory getInventory() { return inv; }

    private void put(int slot, Material m, String name, Consumer<Player> a) {
        ItemStack i = new ItemStack(m);
        var meta = i.getItemMeta();
        meta.displayName(Component.text(name));
        i.setItemMeta(meta);
        inv.setItem(slot, i);
        actions.put(slot, a);
    }
    private void add(Material m, String name, Consumer<Player> a) { if (next < 54) put(next++, m, name, a); }

    static void open(XeroStable x, Player p, String tab) {
        Menu m = new Menu("Xero Stable - " + tab);
        String[] tabs = {"Maps", "Orbitals", "Orbital Settings", "Armies", "Kits", "Missions", "Settings"};
        Material[] icons = {Material.FILLED_MAP, Material.FISHING_ROD, Material.COMPARATOR, Material.SHIELD,
                Material.CHEST, Material.WRITABLE_BOOK, Material.REDSTONE};
        for (int i = 0; i < tabs.length; i++) { String t = tabs[i]; m.put(i, icons[i], t, q -> open(x, q, t)); }
        var c = x.getConfig();
        switch (tab) {
            case "Maps" -> {
                for (String id : c.getConfigurationSection("maps").getKeys(false))
                    m.add(Material.FILLED_MAP, c.getString("maps." + id + ".name"), q -> open(x, q, "map:" + id));
            }
            case "Orbitals" -> {
                for (String o : XeroStable.ORBITALS)
                    m.add(Material.FISHING_ROD, o + " orbital", q -> q.getInventory().addItem(x.orbital(o)));
            }
            case "Orbital Settings" -> {
                for (String s : new String[]{"circle", "heart", "square", "star"})
                    m.add(Material.TNT, "Cannon shape: " + s, q -> { x.shape.put(q.getUniqueId(), s); q.sendMessage("Shape: " + s); });
            }
            case "Armies" -> {
                for (String a : c.getConfigurationSection("armies").getKeys(false))
                    m.add(x.wool(a), c.getString("armies." + a + ".display"), q -> {
                        x.armyOf.put(q.getUniqueId(), a); open(x, q, "Size"); });
            }
            case "Size" -> {
                int size = x.size.getOrDefault(p.getUniqueId(), 10);
                for (int step : new int[]{-100, -10, -1, 1, 10, 100})
                    m.add(step < 0 ? Material.RED_DYE : Material.LIME_DYE, (step > 0 ? "+" : "") + step, q -> {
                        x.size.put(q.getUniqueId(), Math.max(1, Math.min(c.getInt("max-army"), size + step))); open(x, q, "Size"); });
                m.add(Material.EMERALD, "Spawn " + size + " bots", q -> {
                    q.closeInventory(); x.bots.army(q, x.armyOf.get(q.getUniqueId()), size); });
                m.add(Material.BARRIER, "Dismiss army", q -> x.bots.clear(q.getUniqueId()));
            }
            case "Kits" -> {
                for (String k : c.getConfigurationSection("kits").getKeys(false))
                    m.add(Material.CHEST, k + " kit", q -> x.giveKit(q, k));
            }
            case "Missions" -> {
                for (String id : c.getConfigurationSection("missions").getKeys(false))
                    m.add(Material.WRITABLE_BOOK, c.getString("missions." + id + ".name"), q -> x.mission(q, id));
            }
            case "Settings" -> {
                boolean s = c.getBoolean("stun-slam");
                m.add(s ? Material.LIME_DYE : Material.GRAY_DYE, "Stun slam: " + (s ? "ON" : "OFF"), q -> {
                    c.set("stun-slam", !s); x.saveConfig(); open(x, q, "Settings"); });
                m.add(Material.TOTEM_OF_UNDYING, "Get Totem of Null", q -> q.getInventory().addItem(x.totem()));
                m.add(Material.GRASS_BLOCK, "Return to overworld", q -> { q.closeInventory(); q.teleport(Bukkit.getWorlds().get(0).getSpawnLocation()); });
            }
            default -> {
                String id = tab.substring(4);
                boolean on = x.guards.contains(id);
                m.add(Material.ENDER_PEARL, "Enter map", q -> x.enterMap(q, id));
                m.add(on ? Material.LIME_DYE : Material.GRAY_DYE, "Guards: " + (on ? "ON" : "OFF"), q -> {
                    x.setGuards(id, !on); open(x, q, "map:" + id); });
            }
        }
        p.openInventory(m.inv);
    }
}
