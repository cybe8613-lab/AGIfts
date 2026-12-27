package ru.ag.gifts;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Skull;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class AgGifts extends JavaPlugin implements Listener {
    private final MiniMessage mm = MiniMessage.miniMessage();
    private File dataFile;
    private YamlConfiguration data;
    private TextDisplay hologram;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);
        getServer().getPluginManager().registerEvents(this, this);
        spawnHologram();
    }

    @Override
    public void onDisable() {
        removeHologram();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 2 && args[0].equalsIgnoreCase("reset")) {
            if (args[1].equalsIgnoreCase("all")) {
                data.set("players", null);
            } else {
                data.set("players." + Bukkit.getOfflinePlayer(args[1]).getUniqueId(), null);
            }
            save();
            sender.sendMessage("Прогресс сброшен.");
            return true;
        }
        if (args.length != 2 || !args[1].matches("[123]")) return false;
        String id = args[1];

        if (args[0].equalsIgnoreCase("remove")) {
            Location old = gift(id);
            if (old != null && old.getBlock().getType() == Material.PLAYER_HEAD) old.getBlock().setType(Material.AIR);
            data.set("gifts." + id, null);
            save();
            if (id.equals("1")) removeHologram();
            sender.sendMessage("Подарок " + id + " удалён.");
            return true;
        }
        if (!args[0].equalsIgnoreCase("place") || !(sender instanceof Player p)) return false;

        // Смотришь на уже стоящую голову — она станет подарком, иначе ставим под ноги
        Block target = p.getTargetBlockExact(5);
        Block block;
        if (target != null && isHead(target.getType())) {
            block = target;
        } else {
            block = p.getLocation().getBlock();
            if (!block.getType().isAir()) {
                p.sendMessage("Здесь занято, отойди на свободный блок.");
                return true;
            }
            PlayerProfile profile = profile(p.getInventory().getItemInMainHand());
            if (profile == null) {
                p.sendMessage("Возьми голову подарка в руку или заполни texture в config.yml.");
                return true;
            }
            block.setType(Material.PLAYER_HEAD);
            Skull skull = (Skull) block.getState();
            skull.setPlayerProfile(profile);
            skull.update();
        }

        for (String other : List.of("1", "2", "3")) {
            if (!other.equals(id) && block.getLocation().equals(gift(other))) {
                p.sendMessage("Тут уже стоит подарок " + other + ".");
                return true;
            }
        }
        data.set("gifts." + id, block.getWorld().getName() + ";" + block.getX() + ";" + block.getY() + ";" + block.getZ());
        save();
        if (id.equals("1")) {
            removeHologram();
            spawnHologram();
        }
        p.sendMessage("Подарок " + id + " поставлен.");
        return true;
    }

    private PlayerProfile profile(ItemStack hand) {
        if (hand.getItemMeta() instanceof SkullMeta meta && meta.getPlayerProfile() != null) {
            return meta.getPlayerProfile();
        }
        String texture = getConfig().getString("texture", "");
        if (texture.isBlank()) return null;
        PlayerProfile profile = Bukkit.createProfile(UUID.nameUUIDFromBytes(texture.getBytes()));
        profile.setProperty(new ProfileProperty("textures", texture));
        return profile;
    }

    private boolean isHead(Material m) {
        return m == Material.PLAYER_HEAD || m == Material.PLAYER_WALL_HEAD;
    }

    private Location gift(String id) {
        String s = data.getString("gifts." + id);
        if (s == null) return null;
        String[] a = s.split(";");
        World w = Bukkit.getWorld(a[0]);
        return w == null ? null : new Location(w, Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
    }

    private String giftAt(Block b) {
        for (String id : List.of("1", "2", "3")) {
            if (b.getLocation().equals(gift(id))) return id;
        }
        return null;
    }

    private void spawnHologram() {
        Location loc = gift("1");
        if (loc == null || !loc.getWorld().isChunkLoaded(loc.getBlockX() >> 4, loc.getBlockZ() >> 4)) return;
        if (hologram != null && hologram.isValid()) return;
        Component text = mm.deserialize(String.join("<reset><newline>", getConfig().getStringList("hologram")));
        Location at = loc.clone().add(0.5, getConfig().getDouble("hologram-height"), 0.5);
        hologram = loc.getWorld().spawn(at, TextDisplay.class, d -> {
            d.text(text);
            d.setBillboard(Display.Billboard.CENTER);
            d.setLineWidth(400);
            d.setPersistent(false);
        });
    }

    private void removeHologram() {
        if (hologram != null) hologram.remove();
        hologram = null;
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent e) {
        Location loc = gift("1");
        if (loc != null && loc.getWorld().equals(e.getWorld())
                && loc.getBlockX() >> 4 == e.getChunk().getX() && loc.getBlockZ() >> 4 == e.getChunk().getZ()) {
            getServer().getScheduler().runTask(this, this::spawnHologram);
        }
    }

    @EventHandler
    public void onClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null) return;
        if (e.getAction() != Action.LEFT_CLICK_BLOCK && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        String id = giftAt(e.getClickedBlock());
        if (id == null) return;
        e.setCancelled(true);

        Player p = e.getPlayer();
        String path = "players." + p.getUniqueId();
        List<String> found = data.getStringList(path + ".found");
        if (data.getBoolean(path + ".done")) {
            send(p, "done", found.size());
            return;
        }
        if (found.contains(id)) {
            send(p, "already", found.size());
            return;
        }
        found.add(id);
        data.set(path + ".found", found);

        Location center = e.getClickedBlock().getLocation().add(0.5, 0.5, 0.5);
        p.playSound(center, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1f);
        p.playSound(center, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 1f, 1f);
        p.spawnParticle(Particle.FIREWORK, center, 40, 0.3, 0.3, 0.3, 0.05);
        send(p, "found", found.size());

        if (found.size() >= 3) {
            data.set(path + ".done", true);
            save(); // сначала сохраняем, чтобы награду нельзя было получить дважды
            String command = getConfig().getString("case-command", "").replace("%player%", p.getName());
            for (int i = 0; i < getConfig().getInt("case-amount", 3); i++) {
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            }
            Bukkit.broadcast(mm.deserialize(getConfig().getString("messages.broadcast", "").replace("%player%", p.getName())));
        } else {
            save();
        }
    }

    private void send(Player p, String key, int found) {
        p.sendMessage(mm.deserialize(getConfig().getString("messages." + key, "").replace("%found%", String.valueOf(found))));
    }

    // Защита подарков: не ломаются игроками, взрывами и жидкостями
    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (giftAt(e.getBlock()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onLiquid(BlockFromToEvent e) {
        if (giftAt(e.getToBlock()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onEntityExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> giftAt(b) != null);
    }

    @EventHandler
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> giftAt(b) != null);
    }

    private void save() {
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().severe("Не удалось сохранить data.yml: " + ex.getMessage());
        }
    }
}
