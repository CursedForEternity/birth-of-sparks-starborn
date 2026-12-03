package cursed.bos_starborn.core;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import cursed.bos_starborn.BOS;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;

@Mod.EventBusSubscriber(modid = BOS.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class BosCommands {

    private static final SuggestionProvider<CommandSourceStack> SET_SUGGESTIONS = (context, builder) ->
            suggestQuoted(
                    ModularSetManager.getAllSets().keySet().stream().map(ResourceLocation::toString),
                    builder
            );

    private static final SuggestionProvider<CommandSourceStack> TINTABLE_LAYER_SUGGESTIONS = (context, builder) -> {
        if (!(context.getSource().getEntity() instanceof ServerPlayer player)) {
            return builder.buildFuture();
        }
        return suggestQuoted(getTintableLayerKeys(player).stream(), builder);
    };

    private static CompletableFuture<Suggestions> suggestQuoted(
            Stream<String> values,
            SuggestionsBuilder builder
    ) {
        String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
        values.map(StringArgumentType::escapeIfRequired)
                .filter(s -> s.toLowerCase(Locale.ROOT).contains(remaining))
                .forEach(builder::suggest);
        return builder.buildFuture();
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("bos")
                        .requires(source -> source.hasPermission(2))
                        .executes(BosCommands::applyDefaultSet)
                        .then(Commands.literal("demorph")
                                .executes(BosCommands::demorphPlayer))
                        .then(Commands.literal("tint")
                                .then(Commands.literal("reset")
                                        .executes(BosCommands::resetAllTints))
                                .then(Commands.argument("layer", StringArgumentType.string())
                                        .suggests(TINTABLE_LAYER_SUGGESTIONS)
                                        .then(Commands.literal("reset")
                                                .executes(ctx -> resetLayerTint(ctx,
                                                        StringArgumentType.getString(ctx, "layer"))))
                                        .then(Commands.argument("hex", StringArgumentType.greedyString())
                                                .suggests((ctx, builder) -> suggestQuoted(
                                                        Stream.of("#FFFFFF", "#FF0000", "#00FF00", "#0000FF", "#00FFFF", "#FFAA00"),
                                                        builder))
                                                .executes(ctx -> setLayerTint(ctx,
                                                        StringArgumentType.getString(ctx, "layer"),
                                                        StringArgumentType.getString(ctx, "hex"))))))
                        .then(Commands.literal("modular_sets")
                                .then(Commands.argument("torso", StringArgumentType.string())
                                        .suggests(SET_SUGGESTIONS)
                                        .executes(ctx -> applySet(ctx,
                                                StringArgumentType.getString(ctx, "torso"),
                                                null, null, null))

                                        .then(Commands.argument("head", StringArgumentType.string())
                                                .suggests(SET_SUGGESTIONS)
                                                .executes(ctx -> applySet(ctx,
                                                        StringArgumentType.getString(ctx, "torso"),
                                                        StringArgumentType.getString(ctx, "head"),
                                                        null, null))

                                                .then(Commands.argument("arms", StringArgumentType.string())
                                                        .suggests(SET_SUGGESTIONS)
                                                        .executes(ctx -> applySet(ctx,
                                                                StringArgumentType.getString(ctx, "torso"),
                                                                StringArgumentType.getString(ctx, "head"),
                                                                StringArgumentType.getString(ctx, "arms"),
                                                                null))

                                                        .then(Commands.argument("legs", StringArgumentType.string())
                                                                .suggests(SET_SUGGESTIONS)
                                                                .executes(ctx -> applySet(ctx,
                                                                        StringArgumentType.getString(ctx, "torso"),
                                                                        StringArgumentType.getString(ctx, "head"),
                                                                        StringArgumentType.getString(ctx, "arms"),
                                                                        StringArgumentType.getString(ctx, "legs")))
                                                        )
                                                )
                                        )
                                )
                        )
        );
    }

    private static void collectPartTintables(String keyPrefix,
                                             @Nullable ResourceLocation setId,
                                             @Nullable ModularSet.PartSlot slot,
                                             boolean altMode,
                                             Set<String> out) {
        if (setId == null) return;
        ModularSet set = ModularSetManager.getSet(setId);
        if (set == null) return;

        List<TextureLayer> layers;
        if (slot == null) {
            ModularSet.TorsoPart torso = set.torso();
            boolean hasDistinctAlt = torso.altLayers() != null
                    && !torso.altLayers().isEmpty()
                    && torso.altLayers() != torso.layers();
            layers = (altMode && hasDistinctAlt) ? torso.altLayers() : torso.layers();
        } else {
            ModularSet.LimbPart limb = set.limbs().get(slot);
            layers = (limb != null) ? limb.layers() : List.of();
        }

        if (layers == null) return;
        for (int i = 0; i < layers.size(); i++) {
            if (layers.get(i).tintable()) {
                out.add(keyPrefix + ":" + i);
            }
        }
    }

    private static Set<String> getTintableLayerKeys(ServerPlayer player) {
        Set<String> keys = new LinkedHashSet<>();
        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        boolean isAltMode = persisted.getBoolean(TransformerPersistenceEvents.TAG_ALT_MODE);
        ResourceLocation fallback = ModularSetManager.getFirstSetId();

        ResourceLocation torsoId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_TORSO), fallback);
        ResourceLocation headId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_HEAD), torsoId);
        ResourceLocation armsId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_ARMS), torsoId);
        ResourceLocation legsId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_LEGS), torsoId);

        ModularSet torsoSet = torsoId != null ? ModularSetManager.getSet(torsoId) : null;
        boolean hasDistinctAlt = torsoSet != null
                && torsoSet.torso().altLayers() != null
                && !torsoSet.torso().altLayers().isEmpty()
                && torsoSet.torso().altLayers() != torsoSet.torso().layers();

        String torsoPrefix = (isAltMode && hasDistinctAlt) ? "torso_alt" : "torso";
        collectPartTintables(torsoPrefix, torsoId, null, isAltMode, keys);

        collectPartTintables(ModularSet.PartSlot.HEAD.getBoneName(), headId, ModularSet.PartSlot.HEAD, isAltMode, keys);
        collectPartTintables(ModularSet.PartSlot.RIGHT_ARM.getBoneName(), armsId, ModularSet.PartSlot.RIGHT_ARM, isAltMode, keys);
        collectPartTintables(ModularSet.PartSlot.LEFT_ARM.getBoneName(), armsId, ModularSet.PartSlot.LEFT_ARM, isAltMode, keys);
        collectPartTintables(ModularSet.PartSlot.RIGHT_LEG.getBoneName(), legsId, ModularSet.PartSlot.RIGHT_LEG, isAltMode, keys);
        collectPartTintables(ModularSet.PartSlot.LEFT_LEG.getBoneName(), legsId, ModularSet.PartSlot.LEFT_LEG, isAltMode, keys);

        return keys;
    }

    private static String normalizeHex(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() >= 2 && ((s.startsWith("\"") && s.endsWith("\"")) || (s.startsWith("'") && s.endsWith("'")))) {
            s = s.substring(1, s.length() - 1).trim();
        }
        String clean = s.startsWith("#") ? s.substring(1) : s;
        if (!clean.matches("(?i)[0-9a-f]{6}")) return null;
        return "#" + clean.toUpperCase(Locale.ROOT);
    }

    private static int setLayerTint(CommandContext<CommandSourceStack> ctx, String layerKey, String hexRaw) {
        ServerPlayer player;
        try {
            player = ctx.getSource().getPlayerOrException();
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("This command can only be run by a player."));
            return 0;
        }

        Set<String> validLayers = getTintableLayerKeys(player);
        if (!validLayers.contains(layerKey)) {
            ctx.getSource().sendFailure(Component.literal(
                    "Layer '" + layerKey + "' does not exist or is not tintable on your current set."));
            return 0;
        }

        String normalizedHex = normalizeHex(hexRaw);
        if (normalizedHex == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "Invalid hex color '" + hexRaw + "'. Expected format: #RRGGBB (e.g., #FF5500)."));
            return 0;
        }

        TransformerPersistenceEvents.setTintOverride(player, layerKey, normalizedHex);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Set tint for " + layerKey + " to " + normalizedHex), true);
        return 1;
    }

    private static int resetLayerTint(CommandContext<CommandSourceStack> ctx, String layerKey) {
        ServerPlayer player;
        try {
            player = ctx.getSource().getPlayerOrException();
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("This command can only be run by a player."));
            return 0;
        }

        TransformerPersistenceEvents.clearTintOverride(player, layerKey);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Reset tint for " + layerKey + " to JSON default."), true);
        return 1;
    }

    private static int resetAllTints(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player;
        try {
            player = ctx.getSource().getPlayerOrException();
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("This command can only be run by a player."));
            return 0;
        }

        TransformerPersistenceEvents.clearAllTintOverrides(player);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "Reset all custom tints to JSON defaults."), true);
        return 1;
    }

    private static ResourceLocation parseSetId(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        return raw.contains(":")
                ? ResourceLocation.tryParse(raw)
                : new ResourceLocation(BOS.MODID, raw);
    }

    private static int applyDefaultSet(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player;
        try {
            player = ctx.getSource().getPlayerOrException();
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("This command can only be run by a player."));
            return 0;
        }

        ResourceLocation defaultId = ModularSetManager.getFirstSetId();
        if (defaultId == null || ModularSetManager.getSet(defaultId) == null) {
            ctx.getSource().sendFailure(Component.literal("No modular sets are currently loaded."));
            return 0;
        }

        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        boolean currentAltMode = persisted.getBoolean(TransformerPersistenceEvents.TAG_ALT_MODE);

        TransformerPersistenceEvents.saveAndSync(
                player, true, currentAltMode, defaultId, defaultId, defaultId, defaultId
        );

        ctx.getSource().sendSuccess(() -> Component.literal(
                "Morphed into default Modular Set: " + defaultId
        ), true);

        return 1;
    }

    private static int applySet(CommandContext<CommandSourceStack> ctx,
                                String torsoRaw, String headRaw, String armsRaw, String legsRaw) {
        ServerPlayer player;
        try {
            player = ctx.getSource().getPlayerOrException();
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("This command can only be run by a player."));
            return 0;
        }

        ResourceLocation torsoId = parseSetId(torsoRaw);
        if (torsoId == null || ModularSetManager.getSet(torsoId) == null) {
            ctx.getSource().sendFailure(Component.literal("Unknown modular set: " + torsoRaw));
            return 0;
        }

        ResourceLocation headId = (headRaw != null) ? parseSetId(headRaw) : torsoId;
        ResourceLocation armsId = (armsRaw != null) ? parseSetId(armsRaw) : torsoId;
        ResourceLocation legsId = (legsRaw != null) ? parseSetId(legsRaw) : torsoId;

        if (headId == null || ModularSetManager.getSet(headId) == null ||
                armsId == null || ModularSetManager.getSet(armsId) == null ||
                legsId == null || ModularSetManager.getSet(legsId) == null) {
            ctx.getSource().sendFailure(Component.literal("One or more specified limb sets do not exist."));
            return 0;
        }

        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        boolean currentAltMode = persisted.getBoolean(TransformerPersistenceEvents.TAG_ALT_MODE);

        TransformerPersistenceEvents.saveAndSync(
                player, true, currentAltMode, torsoId, headId, armsId, legsId
        );

        ctx.getSource().sendSuccess(() -> Component.literal(
                "Equipped Modular Set -> Torso: " + torsoId +
                        " | Head: " + headId +
                        " | Arms: " + armsId +
                        " | Legs: " + legsId
        ), true);

        return 1;
    }

    private static int demorphPlayer(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player;
        try {
            player = ctx.getSource().getPlayerOrException();
        } catch (Exception e) {
            ctx.getSource().sendFailure(Component.literal("This command can only be run by a player."));
            return 0;
        }

        CompoundTag persisted = player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG);
        ResourceLocation fallback = ModularSetManager.getFirstSetId();

        ResourceLocation torsoId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_TORSO), fallback);
        ResourceLocation headId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_HEAD), torsoId);
        ResourceLocation armsId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_ARMS), torsoId);
        ResourceLocation legsId = TransformerPersistenceEvents.parseOrDefault(
                persisted.getString(TransformerPersistenceEvents.TAG_LEGS), torsoId);

        TransformerPersistenceEvents.saveAndSync(
                player, false, false, torsoId, headId, armsId, legsId
        );

        ctx.getSource().sendSuccess(() -> Component.literal(
                "Demorphed back into human form."
        ), true);

        return 1;
    }
}