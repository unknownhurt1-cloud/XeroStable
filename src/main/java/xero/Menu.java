package xero;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.util.function.BiConsumer;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.*;
import java.util.function.Consumer;

final class Menu {
    private final XeroStable x;
    private final List<ActionButton> buttons = new ArrayList<>();
    private final List<DialogInput> inputs = new ArrayList<>();
    private Menu(XeroStable x) { this.x = x; }

    private void slider(String label, int max, int now) {
        inputs.add(DialogInput.numberRange("amount", text(label), 1f, (float) max)
                .step(1f).initial((float) Math.max(1, Math.min(max, now))).width(300).build());
    }

    private static final String SMALL = "ᴀʙᴄᴅᴇғɢʜɪᴊᴋʟᴍɴᴏᴘǫʀsᴛᴜᴠᴡxʏᴢ";
    private static final String LINE = "<gradient:#f472b6:#a78bfa:#22d3ee><st>                                                  </st></gradient>";

    /** Small-capital lettering for a cleaner look. */
    private static String fancy(String s) {
        StringBuilder out = new StringBuilder();
        for (char ch : s.toLowerCase(Locale.ROOT).toCharArray())
            out.append(ch >= 'a' && ch <= 'z' ? SMALL.charAt(ch - 'a') : ch);
        return out.toString();
    }

    private static Component text(String s) { return MiniMessage.miniMessage().deserialize(s); }

    private void toggle(String name, boolean on, String hint, Consumer<Player> a) {
        button("<white>" + fancy(name) + (on ? "  <green>✔" : "  <red>✖"), hint, a);
    }
    /** A button with a small item picture in front of its name. */
    private void icon(String item, String color, String name, String hint, Consumer<Player> a) {
        button("<sprite:'minecraft:items':item/" + item + "> <" + color + ">" + fancy(name), hint, a);
    }
    private void add(String color, String name, String hint, Consumer<Player> a) {
        button("<" + color + ">" + fancy(name), hint, a);
    }
    private void button(String label, String hint, Consumer<Player> a) {
        button(label, hint, (view, q) -> a.accept(q));
    }
    private void button(String label, String hint, BiConsumer<DialogResponseView, Player> a) {
        buttons.add(ActionButton.create(text(label), text("<#c4b5fd>✧ " + hint), 190,
                DialogAction.customClick((view, who) -> {
                    if (who instanceof Player q) Bukkit.getScheduler().runTask(x, () -> {
                        q.playSound(q.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
                        a.accept(view, q);
                    });
                }, ClickCallback.Options.builder().uses(1).build())));
    }

    static void open(XeroStable x, Player p, String tab) {
        var c = x.getConfig();
        Menu m = new Menu(x);
        String title = tab.equals("Home") ? "XERO MENU" : tab.startsWith("map:") ? c.getString("maps." + tab.substring(4) + ".name") : tab;
        switch (tab) {
            case "Home" -> {
                String[][] tabs = {
                        {"#34d399:#22d3ee", "ender_eye", "Maps", "Every map and its settings"},
                        {"#fbbf24:#f97316", "fire_charge", "Orbitals", "Get orbital rods"},
                        {"#fb7185:#c084fc", "amethyst_shard", "Orbital Settings", "Cannon shapes"},
                        {"#f87171:#ef4444", "netherite_sword", "Armies", "Spawn your army"},
                        {"#60a5fa:#a78bfa", "netherite_chestplate", "Kits", "Protagonist and PvP kits"},
                        {"#fde047:#fbbf24", "totem_of_undying", "Missions", "Story missions"},
                        {"#cbd5e1:#94a3b8", "nether_star", "Settings", "Bots and extras"}};
                for (String[] t : tabs) m.icon(t[1], "gradient:" + t[0], t[2], t[3], q -> open(x, q, t[2]));
            }
            case "Maps" -> {
                for (String id : c.getConfigurationSection("maps").getKeys(false))
                    m.add("white", c.getString("maps." + id + ".name"), "Enter or change guards", q -> open(x, q, "map:" + id));
            }
            case "Orbitals" -> {
                for (String o : XeroStable.ORBITALS) {
                    String picture = switch (o) {
                        case "nuke" -> "fire_charge";
                        case "stab" -> "trident";
                        case "cannon" -> "blaze_powder";
                        case "arrow" -> "spectral_arrow";
                        case "wither" -> "nether_star";
                        case "wolf" -> "wolf_armor";
                        case "windcharge" -> "wind_charge";
                        case "warden" -> "echo_shard";
                        default -> "ender_pearl";
                    };
                    m.icon(picture, "gradient:#fbbf24:#f97316", o, o.equals("pearl") ? "Rains pearls that become Null bots" : "Get a one-use rod",
                            q -> q.getInventory().addItem(x.orbital(o)));
                }
            }
            case "Orbital Settings" -> {
                for (String s : new String[]{"circle", "heart", "square", "star"}) {
                    boolean on = s.equals(x.shape.get(p.getUniqueId()));
                    m.toggle("Shape: " + s, on, "Strike cannon only, one shape at a time", q -> {
                        if (on) x.shape.remove(q.getUniqueId());
                        else x.shape.put(q.getUniqueId(), s);
                        open(x, q, "Orbital Settings");
                    });
                }
            }
            case "Armies" -> {
                for (String a : c.getConfigurationSection("armies").getKeys(false))
                    m.add("red", c.getString("armies." + a + ".display"), "Choose this army", q -> {
                        x.armyOf.put(q.getUniqueId(), a); open(x, q, "Army Size"); });
            }
            case "Army Size" -> {
                int size = x.size.getOrDefault(p.getUniqueId(), 10);
                title = "ARMY SIZE";
                m.slider("Bots", c.getInt("max-army"), size);
                m.button("<green>SPAWN ARMY", "Summon the number on the slider", (view, q) -> {
                    Float amount = view.getFloat("amount");
                    int n = amount == null ? size : Math.round(amount);
                    x.size.put(q.getUniqueId(), n);
                    x.bots.army(q, x.armyOf.get(q.getUniqueId()), n);
                });
                m.add("red", "Dismiss army", "Remove your bots", q -> x.bots.clear(q.getUniqueId()));
            }
            case "Kits" -> {
                for (String k : c.getConfigurationSection("kits").getKeys(false))
                    m.add("white", k + " kit", "Get this kit", q -> x.giveKit(q, k));
            }
            case "Missions" -> {
                for (String id : c.getConfigurationSection("missions").getKeys(false))
                    m.add("gold", c.getString("missions." + id + ".name"), "Start mission", q -> x.mission(q, id));
            }
            case "Settings" -> {
                boolean s = c.getBoolean("stun-slam");
                m.toggle("Stun slam", s, "For mace bots", q -> {
                    c.set("stun-slam", !s); x.saveConfig(); open(x, q, "Settings"); });
                boolean building = c.getBoolean("bot-building", true);
                m.toggle("Bot building", building, "Bots mine and place blocks", q -> {
                    c.set("bot-building", !building); x.saveConfig(); open(x, q, "Settings"); });
                m.add("gold", "Get Totem of Null", "Freezes null bots when popped", q -> q.getInventory().addItem(x.totem()));
                m.add("white", "Return to overworld", "Go back to spawn", q -> q.teleport(Bukkit.getWorlds().get(0).getSpawnLocation()));
            }
            default -> {
                String id = tab.substring(4);
                boolean on = x.guards.contains(id);
                m.add("white", "Enter map", "Teleport there", q -> x.enterMap(q, id));
                m.toggle("Guards", on, "Toggle guards", q -> {
                    x.setGuards(id, !on); open(x, q, "map:" + id); });
                String base = "maps." + id + ".";
                int count = c.getInt(base + "guard-count", 8);
                m.slider("Guards", 1000, count);
                m.button("<white>SET GUARD COUNT", "Uses the number on the slider", (view, q) -> {
                    Float amount = view.getFloat("amount");
                    if (amount != null) c.set(base + "guard-count", Math.round(amount));
                    x.saveConfig();
                    if (on) x.setGuards(id, true);
                    open(x, q, "map:" + id);
                });
                boolean boom = c.getBoolean(base + "explosions", true);
                m.toggle("Explosion damage", boom, "Off keeps the map safe from orbitals", q -> {
                    c.set(base + "explosions", !boom); x.saveConfig(); open(x, q, "map:" + id); });
                World w = x.mapSpawn(id).getWorld();
                boolean night = w.getTime() >= 13000;
                m.toggle("Night", night, "Day or night", q -> { w.setTime(night ? 6000 : 18000); open(x, q, "map:" + id); });
                boolean rain = w.hasStorm();
                m.toggle("Rain", rain, "Weather", q -> { w.setStorm(!rain); open(x, q, "map:" + id); });
                boolean mobs = w.getDifficulty() != Difficulty.PEACEFUL;
                m.toggle("Monsters", mobs, "Off also removes wardens", q -> {
                    w.setDifficulty(mobs ? Difficulty.PEACEFUL : Difficulty.NORMAL); open(x, q, "map:" + id); });
            }
        }
        if (!tab.equals("Home")) m.add("gray", "« Back", "Main menu", q -> open(x, q, "Home"));

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(text(LINE), 400));
        Material show = switch (tab) {
            case "Home" -> Material.NETHER_STAR;
            case "Maps" -> Material.ENDER_EYE;
            case "Orbitals" -> Material.FIRE_CHARGE;
            case "Orbital Settings" -> Material.AMETHYST_SHARD;
            case "Armies", "Army Size" -> Material.NETHERITE_SWORD;
            case "Kits" -> Material.NETHERITE_CHESTPLATE;
            case "Missions" -> Material.TOTEM_OF_UNDYING;
            case "Settings" -> Material.ECHO_SHARD;
            default -> Material.END_CRYSTAL;
        };
        body.add(DialogBody.item(new ItemStack(show)).showTooltip(false).build());
        String line = tab.equals("Home") ? "Choose your module" : tab.startsWith("map:") ? "Set up this map" : "Make your pick";
        body.add(DialogBody.plainMessage(text("<#e9d5ff>" + fancy(line)), 400));
        body.add(DialogBody.plainMessage(text(LINE), 400));
        String heading = "<bold><gradient:#f472b6:#a78bfa:#22d3ee>✦ ✧  " + fancy(title) + "  ✧ ✦";
        p.showDialog(Dialog.create(f -> f.empty()
                .base(DialogBase.builder(text(heading)).body(body).inputs(m.inputs).canCloseWithEscape(true).build())
                .type(DialogType.multiAction(m.buttons)
                        .exitAction(ActionButton.create(text("<#fb7185>✖ " + fancy("close")), null, 190, null))
                        .columns(2).build())));
    }
}
