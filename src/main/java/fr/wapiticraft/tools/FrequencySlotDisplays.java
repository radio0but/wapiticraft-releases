package fr.wapiticraft.tools;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Renders the actual frequency items in the two physical slots, just like Create's link. */
final class FrequencySlotDisplays {
    private static final String TAG_PREFIX = "wapiticraft_frequency_";
    private static final String MOBILE_TAG_PREFIX = TAG_PREFIX + "mobile:";

    private FrequencySlotDisplays() {}

    static void setSlot(ServerLevel level, BlockPos anchor, int slot, String itemId) {
        BlockPos immutable = anchor.immutable();
        String tag = tag(immutable, slot);
        AABB search = new AABB(immutable).inflate(1.5, 2.5, 1.5);
        level.getEntitiesOfClass(Display.ItemDisplay.class, search, entity -> entity.getTags().contains(tag))
            .forEach(Display.ItemDisplay::discard);
        if (itemId.isEmpty()) return;
        net.minecraft.resources.ResourceLocation key = net.minecraft.resources.ResourceLocation.tryParse(itemId);
        if (key == null) return;
        BuiltInRegistries.ITEM.getOptional(key).ifPresent(item -> create(level, immutable, slot, tag, new ItemStack(item)));
    }

    static void remove(ServerLevel level, BlockPos anchor) {
        setSlot(level, anchor, 0, "");
        setSlot(level, anchor, 1, "");
    }

    static void setSlot(ServerLevel level, StudioTarget target, int slot, String itemId) {
        if (!target.isContraption()) {
            setSlot(level, target.position(), slot, itemId);
            return;
        }
        String displayTag = mobileTag(target, slot);
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (entity instanceof Display.ItemDisplay display && display.getTags().contains(displayTag)) display.discard();
        }
    }

    /** Frequency links stay active in SavedData, but their moving item displays are hidden. */
    static void tickMobile(ServerLevel level) {
        for (net.minecraft.world.entity.Entity entity : level.getAllEntities()) {
            if (!(entity instanceof Display.ItemDisplay display)) continue;
            for (String tag : display.getTags()) {
                if (!tag.startsWith(MOBILE_TAG_PREFIX)) continue;
                display.discard();
                break;
            }
        }
    }

    private static String mobileTag(StudioTarget target, int slot) {
        return MOBILE_TAG_PREFIX + target.contraptionId() + ":"
            + Long.toUnsignedString(target.position().asLong(), 36) + ":" + slot;
    }

    private static void create(ServerLevel level, BlockPos anchor, int slot, String tag, ItemStack item) {
        Display.ItemDisplay display = EntityType.ITEM_DISPLAY.create(level);
        if (display == null) return;
        BlockPos renderBlock = anchor;
        var state = level.getBlockState(anchor);
        Direction facing = state.hasProperty(PianoBlock.FACING) ? state.getValue(PianoBlock.FACING)
            : state.hasProperty(GuitarAmplifierBlock.FACING) ? state.getValue(GuitarAmplifierBlock.FACING)
            : state.hasProperty(WapitiComputerBlock.FACING) ? state.getValue(WapitiComputerBlock.FACING)
            : state.hasProperty(MicrophoneBlock.FACING) ? state.getValue(MicrophoneBlock.FACING)
            : Direction.NORTH;
        double x, y, z;
        boolean horizontal = false;
        if (state.is(ModRegistry.PIANO.get())) {
            renderBlock = anchor.above();
            x = slot == 0 ? 5.0 / 16.0 : 11.0 / 16.0;
            y = 8.0 / 16.0;
            z = 4.75 / 16.0;
        } else if (state.is(ModRegistry.GUITAR_AMPLIFIER.get())) {
            x = slot == 0 ? 5.0 / 16.0 : 11.0 / 16.0;
            y = 15.28 / 16.0;
            z = 7.0 / 16.0;
            horizontal = true;
        } else if (state.is(ModRegistry.MICROPHONE.get())) {
            x = slot == 0 ? 5.0 / 16.0 : 11.0 / 16.0;
            y = 4.0 / 16.0;
            z = 4.85 / 16.0;
        } else {
            x = 15.12 / 16.0;
            y = 8.0 / 16.0;
            z = slot == 0 ? 10.0 / 16.0 : 14.0 / 16.0;
        }
        Vec3 world = toWorld(x, z, facing);
        CompoundTag transformTag = new CompoundTag();
        Transformation transform = new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(0.22F), new Quaternionf());
        Transformation.EXTENDED_CODEC.encodeStart(NbtOps.INSTANCE, transform).result()
            .ifPresent(encoded -> transformTag.put(Display.TAG_TRANSFORMATION, encoded));
        transformTag.putString("item_display", "fixed");
        display.load(transformTag);
        display.setPos(renderBlock.getX() + world.x, renderBlock.getY() + y, renderBlock.getZ() + world.z);
        display.setYRot(state.is(ModRegistry.WAPITI_COMPUTER.get())
            ? facing.getClockWise().toYRot() : facing.toYRot());
        display.setXRot(horizontal ? 90.0F : 0.0F);
        display.setNoGravity(true);
        display.setInvulnerable(true);
        display.getSlot(0).set(item);
        display.addTag(tag);
        level.addFreshEntity(display);
    }

    private static Vec3 toWorld(double localX, double localZ, Direction facing) {
        return switch (facing) {
            case EAST -> new Vec3(1.0 - localZ, 0, localX);
            case SOUTH -> new Vec3(1.0 - localX, 0, 1.0 - localZ);
            case WEST -> new Vec3(localZ, 0, 1.0 - localX);
            default -> new Vec3(localX, 0, localZ);
        };
    }

    private static String tag(BlockPos pos, int slot) {
        return TAG_PREFIX + Long.toUnsignedString(pos.asLong(), 36) + "_" + slot;
    }
}
