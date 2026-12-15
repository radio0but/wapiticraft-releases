package fr.wapiticraft.musicians.client;

import fr.wapiticraft.musicians.CommunitySkinCatalog;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Physical-client payload receiver; this class is not referenced on a dedicated server. */
public final class CommunitySkinClientPayloads {
    private CommunitySkinClientPayloads() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToClient(CommunitySkinCatalog.SkinTexture.TYPE, CommunitySkinCatalog.SkinTexture.CODEC,
                (payload, context) -> context.enqueueWork(() ->
                        CommunitySkinTextureCache.accept(payload.publicationId(), payload.png())));
    }
}
