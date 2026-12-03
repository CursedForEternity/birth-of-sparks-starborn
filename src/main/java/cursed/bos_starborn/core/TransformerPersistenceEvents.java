package cursed.bos_starborn.core;

import cursed.bos_starborn.BOS;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

@Mod.EventBusSubscriber(modid = BOS.MODID, bus = Mod.EventBusSubscriber.Bus.FORGE)
public class TransformerPersistenceEvents {

    public static final String TAG_MORPHED = "bos_morphed";
    public static final String TAG_ALT_MODE = "bos_alt_mode";
    public static final String TAG_TORSO = "bos_torso";
    public static final String TAG_HEAD = "bos_head";
    public static final String TAG_ARMS = "bos_arms";
    public static final String TAG_LEGS = "bos_legs";
    public static final String TAG_TINT_OVERRIDES = "bos_tint_overrides";

    private static final String[] ALL_KEYS = {
            TAG_MORPHED, TAG_ALT_MODE, TAG_TORSO, TAG_HEAD, TAG_ARMS, TAG_LEGS, TAG_TINT_OVERRIDES
    };

    public static CompoundTag getPersistedRoot(Player player) {
        CompoundTag data = player.getPersistentData();
        CompoundTag persisted = data.getCompound(Player.PERSISTED_NBT_TAG);
        if (!data.contains(Player.PERSISTED_NBT_TAG, CompoundTag.TAG_COMPOUND)) {
            data.put(Player.PERSISTED_NBT_TAG, persisted);
        }
        return persisted;
    }

    public static Map<String, String> readTintOverrides(CompoundTag persisted) {
        Map<String, String> result = new HashMap<>();
        if (!persisted.contains(TAG_TINT_OVERRIDES, CompoundTag.TAG_COMPOUND)) {
            return result;
        }
        CompoundTag tintsTag = persisted.getCompound(TAG_TINT_OVERRIDES);
        for (String key : tintsTag.getAllKeys()) {
            result.put(key, tintsTag.getString(key));
        }
        return result;
    }

    public static void setTintOverride(ServerPlayer player, String layerKey, String normalizedHex) {
        CompoundTag persisted = getPersistedRoot(player);
        CompoundTag tintsTag = persisted.contains(TAG_TINT_OVERRIDES, CompoundTag.TAG_COMPOUND)
                ? persisted.getCompound(TAG_TINT_OVERRIDES)
                : new CompoundTag();
        tintsTag.putString(layerKey, normalizedHex);
        persisted.put(TAG_TINT_OVERRIDES, tintsTag);
        syncToTrackingAndSelf(player);
    }

    public static void clearTintOverride(ServerPlayer player, String layerKey) {
        CompoundTag persisted = getPersistedRoot(player);
        if (persisted.contains(TAG_TINT_OVERRIDES, CompoundTag.TAG_COMPOUND)) {
            persisted.getCompound(TAG_TINT_OVERRIDES).remove(layerKey);
        }
        syncToTrackingAndSelf(player);
    }

    public static void clearAllTintOverrides(ServerPlayer player) {
        CompoundTag persisted = getPersistedRoot(player);
        persisted.remove(TAG_TINT_OVERRIDES);
        syncToTrackingAndSelf(player);
    }

    public static void saveAndSync(ServerPlayer player, boolean morphed, boolean altMode,
                                    ResourceLocation torsoId, ResourceLocation headId,
                                    ResourceLocation armsId, ResourceLocation legsId) {
        CompoundTag tag = getPersistedRoot(player);
        tag.putBoolean(TAG_MORPHED, morphed);
        tag.putBoolean(TAG_ALT_MODE, altMode);

        if (torsoId != null) tag.putString(TAG_TORSO, torsoId.toString());
        if (headId != null)  tag.putString(TAG_HEAD, headId.toString());
        if (armsId != null)  tag.putString(TAG_ARMS, armsId.toString());
        if (legsId != null)  tag.putString(TAG_LEGS, legsId.toString());

        syncToTrackingAndSelf(player);
    }

    public static void syncLoadoutToClient(ServerPlayer targetStateOwner, ServerPlayer recipient) {
        CompoundTag tag = getPersistedRoot(targetStateOwner);
        boolean morphed = tag.getBoolean(TAG_MORPHED);
        boolean altMode = tag.getBoolean(TAG_ALT_MODE);

        ResourceLocation fallback = ModularSetManager.getFirstSetId();

        ResourceLocation torsoId = parseOrDefault(tag.getString(TAG_TORSO), fallback);
        if (torsoId == null) return;

        ResourceLocation headId = parseOrDefault(tag.getString(TAG_HEAD), torsoId);
        ResourceLocation armsId = parseOrDefault(tag.getString(TAG_ARMS), torsoId);
        ResourceLocation legsId = parseOrDefault(tag.getString(TAG_LEGS), torsoId);
        Map<String, String> tintOverrides = readTintOverrides(tag);

        SyncModularLoadoutPacket packet = new SyncModularLoadoutPacket(
                targetStateOwner.getUUID(), morphed, altMode, torsoId, headId, armsId, legsId, tintOverrides
        );
        BOSNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> recipient), packet);
    }

    public static void syncToTrackingAndSelf(ServerPlayer player) {
        syncLoadoutToClient(player, player);
        for (ServerPlayer other : player.serverLevel().players()) {
            if (other != player) {
                syncLoadoutToClient(player, other);
            }
        }
    }

    public static ResourceLocation parseOrDefault(String raw, ResourceLocation fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        ResourceLocation parsed = ResourceLocation.tryParse(raw);
        return parsed != null ? parsed : fallback;
    }

    @SubscribeEvent
    public static void onPlayerClone(PlayerEvent.Clone event) {
        CompoundTag oldTag = getPersistedRoot(event.getOriginal());
        CompoundTag newTag = getPersistedRoot(event.getEntity());

        for (String key : ALL_KEYS) {
            if (oldTag.contains(key)) {
                newTag.put(key, oldTag.get(key).copy());
            }
        }
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            syncLoadoutToClient(serverPlayer, serverPlayer);
        }
    }

    @SubscribeEvent
    public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            syncLoadoutToClient(serverPlayer, serverPlayer);
        }
    }

    @SubscribeEvent
    public static void onPlayerChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            syncLoadoutToClient(serverPlayer, serverPlayer);
        }
    }

    @SubscribeEvent
    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getTarget() instanceof ServerPlayer targetPlayer
                && event.getEntity() instanceof ServerPlayer observerPlayer) {
            syncLoadoutToClient(targetPlayer, observerPlayer);
        }
    }
}