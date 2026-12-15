package fr.wapiticraft.musicians;

/** Lightweight shared ID checks; safe for both dedicated-server and client class loading. */
public final class SkinIdentity {
    private SkinIdentity() {}
    public static boolean isPublicationId(String id) {
        return id != null && id.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }
}
