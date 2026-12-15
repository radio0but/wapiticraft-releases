package fr.wapiticraft.musicians;

import java.util.regex.Pattern;

/** A single selectable media basename, shared by the client and server. No separators or control characters. */
public final class ShowMediaName {
    private static final Pattern BASENAME=Pattern.compile("[\\p{L}\\p{N}][\\p{L}\\p{N} _().-]{0,91}\\.(?i:mid|midi|wav)");
    private ShowMediaName(){}
    public static boolean valid(String name){return name!=null&&name.length()<=96&&BASENAME.matcher(name).matches();}
}
