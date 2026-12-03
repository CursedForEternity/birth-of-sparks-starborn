package cursed.bos_starborn.core;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

import java.util.List;
import java.util.Map;

public class TorsoOverlayLayer extends GeoRenderLayer<TransformerPlayer> {

    public TorsoOverlayLayer(GeoRenderer<TransformerPlayer> entityRendererIn) {
        super(entityRendererIn);
    }

    @Override
    public void render(PoseStack poseStack, TransformerPlayer animatable, BakedGeoModel bakedModel,
                       RenderType renderType, MultiBufferSource bufferSource, VertexConsumer buffer,
                       float partialTick, int packedLight, int packedOverlay) {

        ModularSet set = ModularSetManager.getSet(animatable.getTorsoSetId());
        if (set == null) return;

        boolean isAlt = animatable.isAltMode();
        List<TextureLayer> layers = isAlt
                ? set.torso().altLayers()
                : set.torso().layers();

        String keyPrefix = isAlt ? "torso_alt:" : "torso:";
        Map<String, String> overrides = animatable.getTintOverrides();

        for (int i = 0; i < layers.size(); i++) {
            TextureLayer layer = layers.get(i);
            String overrideHex = overrides.get(keyPrefix + i);
            if (overrideHex != null) {
                layer = applyHexOverride(layer, overrideHex);
            }

            RenderType layerType = layer.emissive()
                    ? RenderType.entityTranslucentEmissive(layer.texture())
                    : RenderType.entityCutoutNoCull(layer.texture());

            VertexConsumer layerBuffer = bufferSource.getBuffer(layerType);
            int light = layer.getPackedLight(packedLight);

            getRenderer().reRender(
                    bakedModel, poseStack, bufferSource, animatable, layerType,
                    layerBuffer, partialTick, light, packedOverlay,
                    layer.red(), layer.green(), layer.blue(), layer.alpha()
            );
        }
    }

    private static TextureLayer applyHexOverride(TextureLayer layer, String hex) {
        if (!layer.tintable()) return layer;
        String clean = hex.startsWith("#") ? hex.substring(1) : hex;
        int rgb = Integer.parseInt(clean, 16);
        float r = ((rgb >> 16) & 0xFF) / 255.0F;
        float g = ((rgb >> 8) & 0xFF) / 255.0F;
        float b = (rgb & 0xFF) / 255.0F;
        return layer.withDynamicTint(r, g, b);
    }
}