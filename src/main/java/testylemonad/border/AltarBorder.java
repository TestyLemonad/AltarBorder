package testylemonad.border;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.StringJoiner;

public class AltarBorder extends JavaPlugin implements Listener, CommandExecutor {

    private Location altarLocation;
    private double altarRadius;
    private final Map<String, Integer> resourceRewards = new HashMap<>();
    
    // Стационарные эффекты частиц
    private Particle ringParticle;
    private Particle centerParticle;
    private double ringSpeed;
    private int ringDensity;

    // Стационарные настройки поглощения (Успех)
    private Sound successSound;
    private float successVolume;
    private float successPitch;
    private Particle successParticle;
    private int successParticleCount;
    private double successParticleOffset;

    // Стационарные настройки выбрасывания (Неудача)
    private Sound rejectSound;
    private float rejectVolume;
    private float rejectPitch;
    private Particle rejectParticle;
    private int rejectParticleCount;
    private double rejectParticleOffset;
    private double rejectPushForce;
    private double rejectVerticalForce;

    // Общие настройки границы
    private int borderSpeedSeconds;
    private double instantExpansionThreshold;
    private double borderTarget;
    private long borderDeadline;
    private boolean borderAnimating;

    // ПОРТАТИВНЫЙ АЛТАРЬ - НАСТРОЙКИ ПРЕДМЕТА
    private String portableItemName;
    private List<String> portableItemLore;
    private Material portableItemMaterial;
    private Enchantment portableGlowEnchant;
    private int portableGlowLevel;

    // ПОРТАТИВНЫЙ АЛТАРЬ - НАСТРОЙКИ ФУНКЦИОНАЛА
    private int portableScanInterval;
    private double portableAltarRadius;
    private Particle portableRingParticle;
    private Particle portableCenterParticle;
    private double portableRingSpeed;
    private int portableRingDensity;
    private Sound portableSuccessSound;
    private float portableSuccessVolume;
    private float portableSuccessPitch;
    private Particle portableSuccessParticle;
    private Sound portableRejectSound;
    private float portableRejectVolume;
    private float portableRejectPitch;
    private Particle portableRejectParticle;

    private BukkitTask mainTickerTask;
    private BukkitTask portableScannerTask;

    // Aggregated large-expansion notifications, keyed by the contributor's UUID.
    private boolean largeExpansionNotificationsEnabled;
    private double largeExpansionThreshold;
    private double largeExpansionTolerance;
    private long largeExpansionQuietPeriodTicks;
    private String largeExpansionMessage;
    private final Map<UUID, ContributionSession> contributionSessions = new HashMap<>();

    private final NamespacedKey recipeKey = new NamespacedKey(this, "portable_altar");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadPluginConfig();
        Bukkit.getPluginManager().registerEvents(this, this);

        if (getCommand("altarborder") != null) {
            getCommand("altarborder").setExecutor(this);
        }
        
        getLogger().info("AltarBorder запущен на пакете testylemonad.border!");
    }

    @Override
    public void onDisable() {
        stopTasks();
    }

    private void stopTasks() {
        if (mainTickerTask != null) {
            mainTickerTask.cancel();
            mainTickerTask = null;
        }
        if (portableScannerTask != null) {
            portableScannerTask.cancel();
            portableScannerTask = null;
        }
        for (ContributionSession session : contributionSessions.values()) {
            if (session.timeoutTask != null) {
                session.timeoutTask.cancel();
            }
        }
        contributionSessions.clear();
    }

    private void loadPluginConfig() {
        stopTasks();

        reloadConfig();

        // 1. Координаты главного алтаря
        String worldName = getConfig().getString("altar.world", "world");
        altarLocation = new Location(
                Bukkit.getWorld(worldName), 
                getConfig().getDouble("altar.x", 0.0),
                getConfig().getDouble("altar.y", 64.0),
                getConfig().getDouble("altar.z", 0.0)
        );
        altarRadius = getConfig().getDouble("altar.radius", 1.5);

        // Настройки частиц главного алтаря
        ringParticle = parseParticle(getConfig().getString("particles.ring-type", "WITCH"), Particle.WITCH);
        centerParticle = parseParticle(getConfig().getString("particles.center-type", "FLAME"), Particle.FLAME);
        ringSpeed = getConfig().getDouble("particles.ring-speed", 0.1);
        ringDensity = getConfig().getInt("particles.ring-density", 2);

        // Настройки поглощения главного алтаря
        successSound = parseSound(getConfig().getString("success.sound", "BLOCK_PORTAL_TRAVEL"), Sound.BLOCK_PORTAL_TRAVEL);
        successVolume = (float) getConfig().getDouble("success.volume", 0.5);
        successPitch = (float) getConfig().getDouble("success.pitch", 2.0);
        successParticle = parseParticle(getConfig().getString("success.particle-type", "PORTAL"), Particle.PORTAL);
        successParticleCount = getConfig().getInt("success.particle-count", 15);
        successParticleOffset = getConfig().getDouble("success.particle-offset", 0.2);

        // Настройки выбрасывания главного алтаря
        rejectSound = parseSound(getConfig().getString("reject.sound", "ENTITY_CHICKEN_EGG"), Sound.ENTITY_CHICKEN_EGG);
        rejectVolume = (float) getConfig().getDouble("reject.volume", 1.0);
        rejectPitch = (float) getConfig().getDouble("reject.pitch", 0.5);
        rejectParticle = parseParticle(getConfig().getString("reject.particle-type", "SMOKE"), Particle.SMOKE);
        rejectParticleCount = getConfig().getInt("reject.particle-count", 5);
        rejectParticleOffset = getConfig().getDouble("reject.particle-offset", 0.1);
        rejectPushForce = getConfig().getDouble("reject.push-force", 0.6);
        rejectVerticalForce = getConfig().getDouble("reject.vertical-force", 0.4);

        // Общие настройки барьера
        borderSpeedSeconds = Math.max(0, getConfig().getInt("border.speed-seconds", 10));
        instantExpansionThreshold = getConfig().getDouble("border.instant-expansion-threshold", 1000.0);

        // Уведомления суммарного вклада игрока (тихое окно продлевается после каждого предмета)
        largeExpansionNotificationsEnabled = getConfig().getBoolean("large-expansion.enabled", true);
        largeExpansionThreshold = Math.max(0.0, getConfig().getDouble("large-expansion.threshold", 1000.0));
        largeExpansionTolerance = getConfig().getDouble("large-expansion.tolerance", 0.0);
        long quietPeriodSeconds = Math.max(1L, Math.min(1_073_741_823L,
                getConfig().getLong("large-expansion.quiet-period-seconds", 10L)));
        largeExpansionQuietPeriodTicks = quietPeriodSeconds * 20L;
        largeExpansionMessage = getConfig().getString("large-expansion.message",
                "&d[Алтарь] &e{player} &aвнёс большой вклад: граница расширена на &e{size} &aблоков за &e{contributions} &aвклад(ов)!");

        // 2. ЗАГРУЗКА ПОРТАТИВНОГО АЛТАРЯ
        portableItemName = getConfig().getString("portable-altar.item.name", "&dПортативный алтарь").replace("&", "§");
        portableItemLore = getConfig().getStringList("portable-altar.item.lore");
        for (int i = 0; i < portableItemLore.size(); i++) {
            portableItemLore.set(i, portableItemLore.get(i).replace("&", "§"));
        }
        
        try {
            portableItemMaterial = Material.valueOf(getConfig().getString("portable-altar.item.material", "NETHER_STAR").toUpperCase());
        } catch (IllegalArgumentException e) {
            portableItemMaterial = Material.NETHER_STAR;
            getLogger().warning("Некорректный материал предмета портативного алтаря! Выбран NETHER_STAR.");
        }

        try {
            @SuppressWarnings("deprecation")
            Enchantment ench = Enchantment.getByKey(NamespacedKey.minecraft(getConfig().getString("portable-altar.item.glow-enchantment", "unbreaking").toLowerCase()));
            portableGlowEnchant = (ench != null) ? ench : Enchantment.UNBREAKING;
        } catch (Exception e) {
            portableGlowEnchant = Enchantment.UNBREAKING;
        }
        portableGlowLevel = getConfig().getInt("portable-altar.item.glow-level", 1);

        // Функциональные параметры портативного алтаря
        portableScanInterval = getConfig().getInt("portable-altar.functional.scan-interval-ticks", 20);
        portableAltarRadius = getConfig().getDouble("portable-altar.functional.radius", 1.0);
        portableRingParticle = parseParticle(getConfig().getString("portable-altar.functional.particles.ring-type", "FLAME"), Particle.FLAME);
        portableCenterParticle = parseParticle(getConfig().getString("portable-altar.functional.particles.center-type", "HAPPY_VILLAGER"), Particle.HAPPY_VILLAGER);
        portableRingSpeed = getConfig().getDouble("portable-altar.functional.particles.ring-speed", 0.05);
        portableRingDensity = getConfig().getInt("portable-altar.functional.particles.ring-density", 5);

        portableSuccessSound = parseSound(getConfig().getString("portable-altar.functional.success.sound", "EVENT_MOB_EFFECT_TRIAL_OMEN"), Sound.EVENT_MOB_EFFECT_TRIAL_OMEN);
        portableSuccessVolume = (float) getConfig().getDouble("portable-altar.functional.success.volume", 10.0);
        portableSuccessPitch = (float) getConfig().getDouble("portable-altar.functional.success.pitch", 0.8);
        portableSuccessParticle = parseParticle(getConfig().getString("portable-altar.functional.success.particle-type", "TRIAL_OMEN"), Particle.TRIAL_OMEN);

        portableRejectSound = parseSound(getConfig().getString("portable-altar.functional.reject.sound", "BLOCK_STEM_FALL"), Sound.BLOCK_STEM_FALL);
        portableRejectVolume = (float) getConfig().getDouble("portable-altar.functional.reject.volume", 0.5);
        portableRejectPitch = (float) getConfig().getDouble("portable-altar.functional.reject.pitch", 1.1);
        portableRejectParticle = parseParticle(getConfig().getString("portable-altar.functional.reject.particle-type", "SMOKE"), Particle.SMOKE);

        // Загрузка наград за ресурсы
        resourceRewards.clear();
        ConfigurationSection rewardsSection = getConfig().getConfigurationSection("rewards");
        if (rewardsSection != null) {
            for (String key : rewardsSection.getKeys(false)) {
                int value = rewardsSection.getInt(key);
                if (value > 0) resourceRewards.put(key.toUpperCase(java.util.Locale.ROOT), value);
            }
        }

        // Перерегистрация крафта
        registerPortableAltarRecipe();

        // Запуск планировщиков
        startAltarTicker();
        startPortableAltarScanner();
    }

    private Particle parseParticle(String input, Particle def) {
        if (input == null || input.isEmpty()) return def;
        String formatted = input.replace("minecraft:", "").replace(".", "_").toUpperCase().trim();
        try {
            return Particle.valueOf(formatted);
        } catch (IllegalArgumentException e) {
            for (Particle p : Particle.values()) {
                if (p.name().contains(formatted) || formatted.contains(p.name())) return p;
            }
            return def;
        }
    }

    private Sound parseSound(String input, Sound def) {
        if (input == null || input.isEmpty()) return def;
        String formatted = input.replace("minecraft:", "").replace(".", "_").toUpperCase().trim();
        try {
            return Sound.valueOf(formatted);
        } catch (IllegalArgumentException e) {
            for (Sound s : Sound.values()) {
                if (s.name().contains(formatted) || formatted.contains(s.name())) return s;
            }
            return def;
        }
    }

    // Создание ItemStack портативного алтаря
    private ItemStack createPortableAltarItem() {
        ItemStack item = new ItemStack(portableItemMaterial);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(portableItemName);
            meta.setLore(portableItemLore);
            meta.addEnchant(portableGlowEnchant, portableGlowLevel, true);
            meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            item.setItemMeta(meta);
        }
        return item;
    }

    // Регистрация рецепта крафта
    private void registerPortableAltarRecipe() {
        Bukkit.removeRecipe(recipeKey);

        ItemStack result = createPortableAltarItem();
        ShapedRecipe recipe = new ShapedRecipe(recipeKey, result);

        List<String> shapeLines = getConfig().getStringList("portable-altar.recipe.shape");
        if (shapeLines.size() == 3) {
            recipe.shape(shapeLines.get(0), shapeLines.get(1), shapeLines.get(2));
        } else {
            recipe.shape(" P ", "MHE", "DDD"); // Дефолт по картинке, если сбили конфиг
        }

        ConfigurationSection ingredientsSection = getConfig().getConfigurationSection("portable-altar.recipe.ingredients");
        if (ingredientsSection != null) {
            for (String key : ingredientsSection.getKeys(false)) {
                String matName = ingredientsSection.getString(key, "AIR");
                try {
                    Material mat = Material.valueOf(matName.toUpperCase());
                    recipe.setIngredient(key.charAt(0), mat);
                } catch (IllegalArgumentException e) {
                    getLogger().warning("Неправильный материал ингредиента '" + matName + "' для крафта!");
                }
            }
        }
        Bukkit.addRecipe(recipe);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("altarborder.admin")) {
                sender.sendMessage("§cУ вас нет прав на выполнение этой команды!");
                return true;
            }
            
            loadPluginConfig();
            sender.sendMessage("§a[AltarBorder] Конфигурация успешно перезагружена!");
            return true;
        }
        
        sender.sendMessage("§6[AltarBorder] §7Используйте: §e/altarborder reload");
        return true;
    }

    // 1. ТИКЕР ГЛАВНОГО АЛТАРЯ И КРАСИВОЙ АНИМАЦИИ ВСЕХ АЛТАРЕЙ
    private void startAltarTicker() {
        mainTickerTask = new BukkitRunnable() {
            double mainAngle = 0;
            double portableAngle = 0;

            @Override
            public void run() {
                // Анимация стационарного алтаря
                if (altarLocation.getWorld() != null) {
                    mainAngle += ringSpeed;
                    for (int i = 0; i < ringDensity; i++) {
                        double offset = (Math.PI * 2 / ringDensity) * i;
                        double x = altarRadius * Math.cos(mainAngle + offset);
                        double z = altarRadius * Math.sin(mainAngle + offset);
                        Location pLoc = altarLocation.clone().add(x, 0.2, z);
                        altarLocation.getWorld().spawnParticle(ringParticle, pLoc, 1, 0, 0, 0, 0);
                    }
                    if (Math.random() < 0.2) {
                        altarLocation.getWorld().spawnParticle(centerParticle, altarLocation.clone().add(0, 0.5, 0), 3, 0.05, 0.05, 0.05, 0.02);
                    }
                    processAltarLogic(altarLocation, altarRadius, successSound, successVolume, successPitch, successParticle, successParticleCount, successParticleOffset, rejectSound, rejectVolume, rejectPitch, rejectParticle, rejectParticleCount, rejectParticleOffset);
                }

                // Визуальные эффекты (частицы) для портативных алтарей крутятся быстро и плавно в основном тиканье (каждые 2 тика)
                portableAngle += portableRingSpeed;
                for (World world : Bukkit.getWorlds()) {
                    for (ItemFrame frame : world.getEntitiesByClass(ItemFrame.class)) {
                        if (isPortableAltarItem(frame.getItem())) {
                            Location centerLoc = frame.getLocation().getBlock().getLocation().add(0.5, 0.1, 0.5);
                            for (int i = 0; i < portableRingDensity; i++) {
                                double offset = (Math.PI * 2 / portableRingDensity) * i;
                                double x = portableAltarRadius * Math.cos(portableAngle + offset);
                                double z = portableAltarRadius * Math.sin(portableAngle + offset);
                                world.spawnParticle(portableRingParticle, centerLoc.clone().add(x, 0.1, z), 1, 0, 0, 0, 0);
                            }
                            if (Math.random() < 0.2) {
                                world.spawnParticle(portableCenterParticle, centerLoc.clone().add(0, 0.3, 0), 2, 0.05, 0.05, 0.05, 0.01);
                            }
                        }
                    }
                }
            }
        }.runTaskTimer(this, 0L, 2L);
    }

    // 2. СКАНЕР ПРЕДМЕТОВ ВОКРУГ ПОРТАТИВНЫХ РАМОК (Раз в секунду / кастомный интервал)
    private void startPortableAltarScanner() {
        portableScannerTask = new BukkitRunnable() {
            @Override
            public void run() {
                for (World world : Bukkit.getWorlds()) {
                    for (ItemFrame frame : world.getEntitiesByClass(ItemFrame.class)) {
                        if (isPortableAltarItem(frame.getItem())) {
                            Location centerLoc = frame.getLocation().getBlock().getLocation().add(0.5, 0.1, 0.5);
                            processAltarLogic(
                                    centerLoc, portableAltarRadius,
                                    portableSuccessSound, portableSuccessVolume, portableSuccessPitch, portableSuccessParticle, successParticleCount, successParticleOffset,
                                    portableRejectSound, portableRejectVolume, portableRejectPitch, portableRejectParticle, rejectParticleCount, rejectParticleOffset
                            );
                        }
                    }
                }
            }
        }.runTaskTimer(this, 0L, (long) portableScanInterval);
    }

    // Проверка, является ли предмет в рамке портативным алтарем
    private boolean isPortableAltarItem(ItemStack item) {
        if (item == null || item.getType() != portableItemMaterial) return false;
        ItemMeta meta = item.getItemMeta();
        if (meta == null || !meta.hasDisplayName()) return false;
        return meta.getDisplayName().equals(portableItemName);
    }

    @EventHandler(ignoreCancelled = true)
    public void onItemMerge(ItemMergeEvent event) {
        // Vanilla merging keeps only one thrower UUID, which can misattribute the entire stack.
        if (largeExpansionNotificationsEnabled
                && resourceRewards.containsKey(event.getEntity().getItemStack().getType().name())
                && !Objects.equals(event.getEntity().getThrower(), event.getTarget().getThrower())) {
            event.setCancelled(true);
        }
    }

    private double expandBorder(long requestedBlocks) {
        // Keep targeting the primary world, just like the old console command.
        if (Bukkit.getWorlds().isEmpty()) return 0;
        WorldBorder border = Bukkit.getWorlds().getFirst().getWorldBorder();
        double currentSize = border.getSize();
        long now = System.nanoTime();
        long remaining = borderDeadline - now;
        boolean continuing = borderAnimating && remaining > 0 && currentSize < borderTarget;
        double base = continuing ? borderTarget : currentSize;
        double target = Math.min(border.getMaxSize(), base + requestedBlocks);
        if (target <= base) return 0;

        // Never restart the full animation on each stack in a burst.
        long seconds = continuing ? TimeUnit.NANOSECONDS.toSeconds(remaining) : borderSpeedSeconds;
        if (instantExpansionThreshold > 0 && target - currentSize >= instantExpansionThreshold) seconds = 0;
        if (seconds == 0) {
            border.setSize(target);
        } else {
            border.setSize(target, seconds);
        }
        borderTarget = target;
        borderDeadline = now + TimeUnit.SECONDS.toNanos(seconds);
        borderAnimating = seconds > 0;
        return Math.min(requestedBlocks, border.getMaxSize() - base);
    }

    private void recordContribution(Item item, String material, int amount, double blocksAdded) {
        if (!largeExpansionNotificationsEnabled) return;

        UUID contributorId = item.getThrower();
        if (contributorId == null) return;

        ContributionSession session = contributionSessions.computeIfAbsent(contributorId, id -> {
            Player onlinePlayer = Bukkit.getPlayer(id);
            String playerName = onlinePlayer != null ? onlinePlayer.getName() : Bukkit.getOfflinePlayer(id).getName();
            return new ContributionSession(playerName == null ? id.toString() : playerName);
        });

        session.blocksAdded += blocksAdded;
        session.itemAmount += amount;
        session.contributions++;
        session.items.merge(material, (long) amount, Long::sum);

        if (session.timeoutTask != null) session.timeoutTask.cancel();
        session.timeoutTask = new BukkitRunnable() {
            @Override
            public void run() {
                if (contributionSessions.get(contributorId) != session) return;
                contributionSessions.remove(contributorId);
                notifyLargeExpansion(session);
            }
        }.runTaskLater(this, largeExpansionQuietPeriodTicks);
    }

    private void notifyLargeExpansion(ContributionSession session) {
        double effectiveThreshold = Math.max(0.0, largeExpansionThreshold + largeExpansionTolerance);
        if (session.blocksAdded < effectiveThreshold) return;

        StringJoiner itemSummary = new StringJoiner(", ");
        session.items.keySet().stream().sorted().forEach(type ->
                itemSummary.add(type.replace("_", " ") + " x" + session.items.get(type)));

        String message = largeExpansionMessage
                .replace("{player}", session.playerName)
                .replace("{size}", java.math.BigDecimal.valueOf(session.blocksAdded).stripTrailingZeros().toPlainString())
                .replace("{threshold}", String.valueOf(effectiveThreshold))
                .replace("{contributions}", String.valueOf(session.contributions))
                .replace("{amount}", String.valueOf(session.itemAmount))
                .replace("{items}", itemSummary.toString());
        Bukkit.broadcastMessage(message.replace("&", "§"));
    }

    private static class ContributionSession {
        private final String playerName;
        private final Map<String, Long> items = new HashMap<>();
        private double blocksAdded;
        private long itemAmount;
        private long contributions;
        private BukkitTask timeoutTask;

        private ContributionSession(String playerName) {
            this.playerName = playerName;
        }
    }

    // Общая механика работы логики алтаря (для главного и переносных)
    private void processAltarLogic(Location center, double radius, Sound sSound, float sVol, float sPit, Particle sPart, int sCount, double sOffset, Sound rSound, float rVol, float rPit, Particle rPart, int rCount, double rOffset) {
        if (center.getWorld() == null) return;
        
        center.getWorld().getNearbyEntities(center, radius, 1.0, radius).forEach(entity -> {
            if (entity instanceof Item) {
                Item itemEntity = (Item) entity;
                if (!itemEntity.isValid() || itemEntity.hasMetadata("altar_processed")) return;

                ItemStack stack = itemEntity.getItemStack();
                String typeName = stack.getType().name();
                int amount = stack.getAmount();

                long reward = (long) resourceRewards.getOrDefault(typeName, 0) * amount;
                double blocksToAdd = reward > 0 ? expandBorder(reward) : 0;
                if (blocksToAdd > 0) {
                    recordContribution(itemEntity, typeName, amount, blocksToAdd);
                    Location itemLocation = itemEntity.getLocation();
                    itemEntity.remove();

                    center.getWorld().spawnParticle(sPart, itemLocation, sCount, sOffset, sOffset, sOffset, 0.5);
                    center.getWorld().playSound(center, sSound, sVol, sPit);
                } else {
                    Player thrower = null;
                    double closestDist = 10.0;
                    for (Player p : center.getWorld().getPlayers()) {
                        double dist = p.getLocation().distance(center);
                        if (dist < closestDist) {
                            closestDist = dist;
                            thrower = p;
                        }
                    }

                    Vector pushVector;
                    if (thrower != null) {
                        pushVector = thrower.getLocation().toVector().subtract(itemEntity.getLocation().toVector()).normalize();
                    } else {
                        pushVector = new Vector(Math.random() - 0.5, 1.0, Math.random() - 0.5).normalize();
                    }

                    pushVector.multiply(rejectPushForce).setY(rejectVerticalForce); 
                    itemEntity.setVelocity(pushVector);

                    itemEntity.setMetadata("altar_processed", new org.bukkit.metadata.FixedMetadataValue(AltarBorder.this, true));
                    Bukkit.getScheduler().runTaskLater(AltarBorder.this, () -> {
                        if (itemEntity.isValid()) itemEntity.removeMetadata("altar_processed", AltarBorder.this);
                    }, 10L);

                    center.getWorld().playSound(itemEntity.getLocation(), rSound, rVol, rPit);
                    center.getWorld().spawnParticle(rPart, itemEntity.getLocation(), rCount, rOffset, rOffset, rOffset, 0.01);
                }
            }
        });
    }
}