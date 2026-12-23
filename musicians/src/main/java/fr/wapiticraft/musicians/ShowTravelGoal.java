package fr.wapiticraft.musicians;

import java.util.UUID;

import fr.wapiticraft.tools.GuitarStandBlock;
import fr.wapiticraft.tools.api.GuitarInstruments;
import java.util.Comparator;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;

final class ShowTravelGoal extends Goal {
    private static final String CONTRACT = "WapiticraftShowAssignment";
    private static final String POSITION = "WapiticraftShowPosition";
    private static final String MESSAGE = "show.wapiticraft_musicians.";
    private static final long LEAD_TICKS = 2400;
    private final MusicianEntity musician;
    private record Station(BlockPos seat, StageInstruments.Role role, BlockPos device) {
        boolean standing() { return device != null; }
        MusicalSkill skill() {
            return switch (role) {
                case PIANO -> MusicalSkill.PIANO;
                case DRUMS -> MusicalSkill.DRUMS;
                case GUITAR -> MusicalSkill.GUITAR;
                case SINGING -> MusicalSkill.SINGING;
            };
        }
        PracticeInstrument instrument() {
            return role == StageInstruments.Role.PIANO ? PracticeInstrument.PIANO : PracticeInstrument.DRUMS;
        }
    }

    private Station target;
    private boolean mountedByShow;
    private boolean carryingShowGuitar;
    private long nextPathTick;
    private long performingTicks;
    private boolean returning;
    private long targetTime;
    private java.util.UUID targetContract;
    private boolean targetBand;

    ShowTravelGoal(MusicianEntity musician) {
        this.musician = musician;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    static java.util.List<MusicianConversation.StageOption> options(MusicianEntity musician, ServerPlayer player,
                                                                    java.util.UUID contract) {
        if (!musician.isRecruited()) {
            reply(player, "recruit_first");
            return java.util.List.of();
        }
        BlockPos stage = eligibleStage(player, contract);
        if (stage == null) return java.util.List.of();
        var options = destinations(musician, player.serverLevel(), stage)
                .sorted(Comparator.comparing(Station::role).thenComparing(Station::seat))
                .limit(256)
                .map(station -> new MusicianConversation.StageOption(station.seat(),
                        Component.translatable(MESSAGE + "position_option", roleName(station.role()),
                                station.seat().getX(), station.seat().getY(), station.seat().getZ())))
                .toList();
        if (options.isEmpty()) reply(player, "no_position");
        return options;
    }

    static boolean offer(MusicianEntity musician, ServerPlayer player, java.util.UUID id, BlockPos requested) {
        if (!musician.isRecruited()) {
            reply(player, "recruit_first");
            return false;
        }
        var stage = eligibleStage(player, id);
        if (stage == null) return false;
        if (ScheduledShowData.get(player.serverLevel()).hasBandBooking(musician.getUUID())) {
            reply(player, "band_booking_conflict");
            return false;
        }
        var station = destination(musician, player.serverLevel(), stage, requested);
        if (station == null) {
            reply(player, "invalid_position");
            return false;
        }
        musician.getPersistentData().putUUID(CONTRACT, id);
        musician.getPersistentData().putLong(POSITION, station.seat().asLong());
        reply(player, "assigned_position", musician.getDisplayName(), roleName(station.role()));
        return true;
    }

    static UUID individualAssignment(MusicianEntity musician) {
        var data = musician.getPersistentData();
        return data.hasUUID(CONTRACT) ? data.getUUID(CONTRACT) : null;
    }

    private static BlockPos eligibleStage(ServerPlayer player, java.util.UUID id) {
        var world = player.serverLevel();
        var data = ScheduledShowData.get(world);
        var show = id == null ? null : data.findByContract(id).orElse(null);
        if (show == null || show.status() != ScheduledShowData.Status.SCHEDULED || data.bandPlan(id).isPresent()) {
            reply(player, "schedule_first");
            return null;
        }
        if (!show.ownerId().equals(player.getUUID())) {
            reply(player, "owner_required");
            return null;
        }
        BlockPos stage = data.stage(id);
        if (stage == null || world != world.getServer().overworld()) {
            reply(player, "link_stage_first");
            return null;
        }
        return stage;
    }

    private static Component roleName(StageInstruments.Role role) {
        return Component.translatable(MESSAGE + "role." + role.name().toLowerCase(java.util.Locale.ROOT));
    }

    private static void reply(ServerPlayer player, String key, Object... arguments) {
        player.displayClientMessage(Component.translatable(MESSAGE + key, arguments), true);
    }

    private static Station destination(MusicianEntity musician, ServerLevel world, BlockPos stage) {
        var assignment = musician.getPersistentData();
        return destination(musician, world, stage, assignment.contains(POSITION)
                ? BlockPos.of(assignment.getLong(POSITION)) : null);
    }

    private static Station destination(MusicianEntity musician, ServerLevel world, BlockPos stage, BlockPos requested) {
        return destinations(musician, world, stage)
                .filter(station -> requested == null || station.seat().equals(requested))
                .min(Comparator.<Station>comparingInt(station -> -MusicianProfiles.skill(musician, station.skill()))
                        .thenComparingDouble(station -> musician.distanceToSqr(Vec3.atBottomCenterOf(station.seat()))))
                .orElse(null);
    }

    private static java.util.stream.Stream<Station> destinations(MusicianEntity musician, ServerLevel world, BlockPos stage) {
        if (stage == null || world != world.getServer().overworld()) return java.util.stream.Stream.empty();
        var layout = StageInstruments.scan(world, StageInstruments.tiles(world, stage));
        var seats = layout.seats().entrySet().stream()
                .map(entry -> new Station(entry.getKey(), entry.getValue(), null))
                .filter(station -> musician.isMountedAtInstrumentSeat(station.instrument(), station.seat())
                        || !fr.wapiticraft.tools.InstrumentSeatRegistry.isOccupied(world, station.seat()));
        var standing = layout.standing().entrySet().stream()
                .map(entry -> new Station(entry.getKey(), entry.getValue().role(), entry.getValue().instrument()))
                .filter(station -> station.role() != StageInstruments.Role.GUITAR || musician.getMainHandItem().isEmpty())
                .filter(station -> MusicianInstrumentPractice.isClaimAvailable(world, station.seat(), musician.getUUID()));
        return java.util.stream.Stream.concat(seats, standing)
                .filter(station -> MusicianInstrumentPractice.isClaimAvailable(world, station.seat(), musician.getUUID()))
                .filter(station -> MusicianProfiles.skill(musician, station.skill()) > 0);
    }

    private Station continuedDestination(ServerLevel level, BlockPos stage) {
        if (target == null || !target.standing()) return destination(musician, level, stage);
        if (stage == null || !level.hasChunkAt(target.seat()) || !level.hasChunkAt(target.device())) return null;
        var marker = level.getBlockState(target.seat());
        if (!marker.is(MusicianRegistry.STAGE_POSITION_MAT.get())
                || marker.getValue(StagePositionMat.SINGER) != (target.role() == StageInstruments.Role.SINGING)) return null;
        if (!StageInstruments.tiles(level, stage).contains(target.seat().below())) return null;
        boolean connected = target.role() == StageInstruments.Role.SINGING
                ? level.getBlockState(target.device()).is(fr.wapiticraft.tools.ModRegistry.MICROPHONE.get())
                : GuitarStandBlock.getCompleteStandBase(level, target.device()) != null
                    && (carryingShowGuitar ? GuitarInstruments.isGuitar(musician.getMainHandItem())
                        : level.getBlockState(target.device()).getValue(GuitarStandBlock.HAS_GUITAR));
        return connected && MusicianInstrumentPractice.tryClaim(level, target.seat(), musician.getUUID()) ? target : null;
    }

    static boolean hasShowToday(MusicianEntity musician,ServerLevel level){
        var assigned=musician.getPersistentData();
        var schedules=ScheduledShowData.get(level);
        if(schedules.bandShowToday(musician.getUUID(),level.getDayTime(),System.currentTimeMillis()))return true;
        if(!assigned.hasUUID(CONTRACT))return false;
        var show=schedules.findByContract(assigned.getUUID(CONTRACT)).orElse(null);
        if(show==null||schedules.stage(show.contractId())==null)return false;
        if(show.status()==ScheduledShowData.Status.STARTED)return true;
        if(show.status()!=ScheduledShowData.Status.SCHEDULED&&show.status()!=ScheduledShowData.Status.FINISHED
            &&show.status()!=ScheduledShowData.Status.SHORTENED)return false;
        long time=level.getDayTime();
        if(schedules.realTime(show)==null)return Math.floorDiv(show.scheduledOverworldTick(),24000L)==Math.floorDiv(time,24000L);
        // Express a real booking relative to the current in-game day; regular stage travel also preempts this goal.
        long deltaMs=show.scheduledOverworldTick()-System.currentTimeMillis();
        long withinDay=Math.floorMod(time,24000L);
        return deltaMs>=-withinDay*50&&deltaMs<(24000-withinDay)*50;
    }

    private Station currentTarget(boolean continuing) {
        if (!(musician.level() instanceof ServerLevel world) || world != world.getServer().overworld()) return null;
        var shows = ScheduledShowData.get(world);
        var call = !continuing || targetBand ? shows.bandCall(musician.getUUID(), continuing ? targetContract : null,
                world.getDayTime(), System.currentTimeMillis(), mountedByShow) : null;
        if (call != null) {
            var stage = shows.stage(call.show().contractId());
            var a = call.placement();
            if (continuing && (targetTime != call.show().scheduledOverworldTick() || target == null
                    || !target.seat().equals(a.position()) || target.skill() != a.role())) return null;
            var station = continuing && target.standing() && carryingShowGuitar
                    ? continuedDestination(world, stage)
                    : destinations(musician, world, stage)
                      .filter(s -> s.seat().equals(a.position()) && s.skill() == a.role()).findFirst().orElse(null);
            if (station != null && !continuing) {
                targetBand = true;
                targetTime = call.show().scheduledOverworldTick();
                targetContract = call.show().contractId();
            }
            return station;
        }
        if (continuing && targetBand) return null;
        var id = individualAssignment(musician);
        if (id == null) return null;
        var show = shows.findByContract(id).orElse(null);
        if (show == null || (continuing && (!id.equals(targetContract)
                || show.scheduledOverworldTick() != targetTime
                || (target != null && musician.getPersistentData().contains(POSITION)
                    && target.seat().asLong() != musician.getPersistentData().getLong(POSITION))))) return null;
        if (!continuing) {
            targetBand = false;
            targetContract = id;
            targetTime = show.scheduledOverworldTick();
        }
        if (show.status() == ScheduledShowData.Status.STARTED)
            return continuing ? continuedDestination(world, shows.stage(id)) : destination(musician, world, shows.stage(id));
        if (show.status() != ScheduledShowData.Status.SCHEDULED) return null;
        boolean real = shows.realTime(show) != null;
        long remaining = show.scheduledOverworldTick() - (real ? System.currentTimeMillis()
                : world.getServer().overworld().getDayTime());
        return remaining >= (real && mountedByShow ? -5000 : 0) && remaining <= (real ? 120_000 : LEAD_TICKS) ? (continuing ? continuedDestination(world, shows.stage(id)) : destination(musician, world, shows.stage(id))) : null;
    }

    // A musician may have been saved mounted on an ordinary Create seat, with transient practice state gone.
    static boolean canLeaveSeat(MusicianEntity musician){
        return musician.getVehicle() instanceof com.simibubi.create.content.contraptions.actors.seat.SeatEntity
            && !musician.holdsShowSeat();
    }
    // Create's default dismount can leave the mob suspended over the cushion. Use vanilla's
    // safe dismount search for the adjacent floor. No long-distance teleport or blocked-wall bypass.
    static void leaveOrdinarySeat(MusicianEntity musician,ServerLevel level,BlockPos destination){
        if(!canLeaveSeat(musician))return;
        BlockPos origin=musician.getVehicle().blockPosition();
        musician.stopRiding();
        java.util.stream.Stream.of(net.minecraft.core.Direction.NORTH,net.minecraft.core.Direction.SOUTH,
            net.minecraft.core.Direction.EAST,net.minecraft.core.Direction.WEST)
            .map(origin::relative).filter(level::hasChunkAt).filter(p->level.getWorldBorder().isWithinBounds(p))
            .filter(p->level.getFluidState(p).isEmpty()&&level.getBlockState(p.below()).isFaceSturdy(level,p.below(),net.minecraft.core.Direction.UP))
            .sorted(Comparator.comparingDouble(p->p.distSqr(destination)))
            .map(p->net.minecraft.world.entity.vehicle.DismountHelper.findSafeDismountLocation(musician.getType(),level,p,false))
            .filter(java.util.Objects::nonNull)
            .filter(v->net.minecraft.world.entity.vehicle.DismountHelper.canDismountTo(level,v,musician,net.minecraft.world.entity.Pose.STANDING))
            .findFirst().ifPresent(v->{musician.dismountTo(v.x,v.y,v.z);musician.setDeltaMovement(Vec3.ZERO);});
    }
    @Override public boolean canUse() {
        if (musician.isSleeping() || musician.isPassenger() && !canLeaveSeat(musician)) return false;
        if (returning) return !MusicianPractice.hasPendingCommitReturn(musician);
        target = currentTarget(false);
        return target != null;
    }

    @Override public boolean canContinueToUse() {
        if (returning) return !musician.isSleeping() && !MusicianPractice.hasPendingCommitReturn(musician);
        return target != null && !musician.isSleeping() && (mountedByShow && !target.standing()
                        ? musician.isMountedAtInstrumentSeat(target.instrument(), target.seat())
                        : !musician.isPassenger())
                && target.equals(currentTarget(true));
    }

    boolean waitingAtBandStation(UUID contract) {
        return targetBand && mountedByShow && target != null && contract.equals(targetContract)
                && musician.isAlive() && (target.standing() ? atStandingPosition()
                    : musician.isMountedAtInstrumentSeat(target.instrument(), target.seat()));
    }

    private boolean atStandingPosition() {
        return target != null && target.standing() && musician.onGround()
                && musician.blockPosition().equals(target.seat())
                && musician.distanceToSqr(Vec3.atBottomCenterOf(target.seat())) <= 0.16;
    }

    boolean holdsShowSeat() {
        return mountedByShow && target != null && !target.standing()
                && musician.isMountedAtInstrumentSeat(target.instrument(), target.seat());
    }

    @Override public void start() {
        if(target!=null && musician.level() instanceof ServerLevel level)leaveOrdinarySeat(musician,level,target.seat());
        nextPathTick = 0;
        performingTicks = 0;
    }

    @Override public void tick() {
        if (!(musician.level() instanceof ServerLevel level)) return;
        if (returning) {
            if (level.getGameTime() < nextPathTick) return;
            nextPathTick = level.getGameTime() + 20;
            BlockPos fridge = musician.getRestrictCenter();
            if (!musician.hasRestriction() || (level.hasChunkAt(fridge)
                    && musician.distanceToSqr(Vec3.atBottomCenterOf(fridge)) <= 4.0)) {
                returning = false;
                musician.getNavigation().stop();
                return;
            }
            navigateAdjacent(musician, level, fridge);
            return;
        }
        if (target == null) return;
        // A standing performer can be shoved away from its mat while waiting for the show.
        // Re-acquire the assigned position rather than remaining indefinitely "mounted" elsewhere.
        if (mountedByShow && target.standing() && !atStandingPosition()) {
            mountedByShow = false;
            nextPathTick = 0;
        }
        if (mountedByShow) {
            if (target.standing() && target.role() == StageInstruments.Role.GUITAR) {
                float yaw = level.getBlockState(target.seat()).getValue(StagePositionMat.FACING).toYRot();
                musician.setYRot(yaw);
                musician.setYBodyRot(yaw);
                musician.setYHeadRot(yaw);
            }
            var world = level.getServer().overworld();
            var clock = ConcertClock.forServer(level.getServer());
            var snapshot = clock.snapshot(world);
            var data = ScheduledShowData.get(level);
            var id = targetContract;
            var show = data.findByContract(id).orElse(null);
            if (target.standing() && target.role() == StageInstruments.Role.SINGING) {
                if (show != null && show.status() == ScheduledShowData.Status.STARTED) {
                    if(musician.isEncoreGuest() && carryingShowGuitar) {
                        musician.setGuitarPracticeState(true, 1.0F);
                        musician.getLookControl().setLookAt(Vec3.atLowerCornerWithOffset(target.device(), 0.5, 1.53, 0.5));
                    } else {
                        musician.setSingingPerformance(true);
                        SingingPracticeGoal.animateOnStage(musician, target.seat(), target.device());
                    }
                } else {
                    musician.getLookControl().setLookAt(Vec3.atLowerCornerWithOffset(target.device(), 0.5, 1.53, 0.5));
                }
            } else if (target.standing() && show != null && show.status() == ScheduledShowData.Status.STARTED) {
                musician.setGuitarPracticeState(true, 1.0F);
            }
            if (show != null && show.status() == ScheduledShowData.Status.STARTED) {
                if (!target.standing()) animateSeated(world, data.stage(id));
                int skill = MusicianProfiles.skill(musician, target.skill());
                // A fully trained member of a recorded band can finish its complete set;
                // OggStagePlayback controls the end of the real recording.
                if (++performingTicks >= performanceLimitTicks(skill) && !(targetBand && skill >= 100)) {
                    com.mojang.logging.LogUtils.getLogger().info("Show {} shortened: skill limit member={} role={} skill={} activeTicks={}",id,musician.getDisplayName().getString(),target.skill(),skill,performingTicks);
                    data.shortenPlayback(id);
                }
                return;
            }
            if (targetBand) return; // The group playback controller owns the start, not the first performer to arrive.
            if (show != null && data.realTime(show) != null) {
                if (data.startAt(id, System.currentTimeMillis())) ShowMidiPlayback.start(world, id);
            } else if (snapshot.health() != ConcertClock.ClockHealth.TIME_JUMPED
                    && snapshot.lastTimeJumpGameTick() == Long.MIN_VALUE) {
                if (data.startAt(id, world.getDayTime())) ShowMidiPlayback.start(world, id);
            }
            return;
        }
        long now = level.getGameTime();
        if (now < nextPathTick) return;
        nextPathTick = now + 20;
        BlockPos seat = target.seat();
        if (target.standing()) {
            if (!MusicianInstrumentPractice.tryClaim(level, seat, musician.getUUID())) return;
            if (target.role() == StageInstruments.Role.SINGING && musician.isEncoreGuest() && !carryingShowGuitar) {
                var prop=SecretEncore.instrument(level,musician.getUUID());
                if(GuitarInstruments.isGuitar(prop) && musician.getMainHandItem().isEmpty()){
                    musician.setItemSlot(EquipmentSlot.MAINHAND,prop);
                    carryingShowGuitar=true;
                }
            }
            if (target.role() == StageInstruments.Role.GUITAR && !carryingShowGuitar) {
                if (!musician.getMainHandItem().isEmpty()) return;
                BlockPos stand = target.device();
                if (!canReachInteraction(level, stand)) {
                    navigateAdjacent(musician, level, stand);
                    return;
                }
                if (musician.isEncoreGuest()) {
                    var prop=SecretEncore.instrument(level,musician.getUUID());
                    if (prop.isEmpty()) return;
                    musician.setItemSlot(EquipmentSlot.MAINHAND,prop);
                    carryingShowGuitar=true;
                } else {
                if (!GuitarStandBlock.tryReserveInstrument(level, stand, musician.getUUID())) return;
                ItemStack guitar = GuitarStandBlock.takeReservedInstrument(level, stand, musician.getUUID());
                GuitarStandBlock.releaseReservation(level, stand, musician.getUUID());
                if (guitar.isEmpty()) return;
                musician.setItemSlot(EquipmentSlot.MAINHAND, guitar);
                musician.setGuaranteedDrop(EquipmentSlot.MAINHAND);
                MusicianPractice.rememberReturnStand(musician, level, stand);
                MusicianPractice.markPendingCommitReturn(musician);
                carryingShowGuitar = true;
                }
            }
            if (atStandingPosition()) {
                mountedByShow = true;
                if (target.role() == StageInstruments.Role.GUITAR) {
                    float yaw = level.getBlockState(seat).getValue(StagePositionMat.FACING).toYRot();
                    musician.setYRot(yaw);
                    musician.setYBodyRot(yaw);
                    musician.setYHeadRot(yaw);
                }
                musician.getNavigation().stop();
                tick();
            } else {
                if (recenterStandingMusician(musician, level, seat)) nextPathTick=now;
                else navigateExactly(musician, seat);
            }
            return;
        }
        if (canReachInteraction(level, seat)
                && fr.wapiticraft.tools.InstrumentSeatRegistry.sitDown(level, seat, musician)) {
            mountedByShow = musician.isMountedAtInstrumentSeat(target.instrument(), seat);
            if (mountedByShow) {
                musician.getNavigation().stop();
                tick();
                return;
            }
        }
        navigateAdjacent(musician, level, seat);
    }

    @Override public void stop() {
        musician.getNavigation().stop();
        if (targetContract != null && target != null && musician.level() instanceof ServerLevel level) {
            var show = ScheduledShowData.get(level).findByContract(targetContract).orElse(null);
            returning = show != null && (show.status() == ScheduledShowData.Status.FINISHED
                    || show.status() == ScheduledShowData.Status.SHORTENED
                    || show.status() == ScheduledShowData.Status.CANCELLED
                    || (targetBand && show.status() == ScheduledShowData.Status.NEEDS_RESCHEDULE));
        }
        if (target != null && target.standing()) {
            if (musician.level() instanceof ServerLevel level)
                MusicianInstrumentPractice.releaseClaim(level, target.seat(), musician.getUUID());
            if (target.role() == StageInstruments.Role.SINGING) musician.setSingingPerformance(false);
            if (carryingShowGuitar) musician.setGuitarPracticeState(false, 0.0F);
        } else if (mountedByShow) {
            mountedByShow=false;musician.endInstrumentPractice();
            if(musician.level() instanceof ServerLevel level)leaveOrdinarySeat(musician,level,musician.getRestrictCenter());
        }
        carryingShowGuitar = false;
        mountedByShow = false;
        target = null;
    }

    private void animateSeated(ServerLevel level, BlockPos stage) {
        if (performingTicks == 0) {
            BlockPos seat = target.seat();
            BlockPos instrument = target.role() == StageInstruments.Role.PIANO
                    ? seat.relative(level.getBlockState(seat).getValue(
                            net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING))
                    : StageInstruments.find(level, stage).entrySet().stream()
                            .filter(entry -> entry.getValue() == StageInstruments.Role.DRUMS
                                    && fr.wapiticraft.tools.DrumMatBlock.isSeatForMat(level, seat, entry.getKey()))
                            .map(java.util.Map.Entry::getKey).findFirst().orElse(seat);
            musician.beginInstrumentPractice(target.instrument(), seat, instrument);
        }
        musician.tickSeatedShowAnimation(target.instrument(), level.getGameTime());
    }

    static long performanceLimitTicks(int skill) {
        return 20L * (60 + 3L * Math.max(0, Math.min(100, skill)));
    }

    private boolean canReachInteraction(ServerLevel level, BlockPos position) {
        if (!musician.onGround() || Math.abs(musician.getY() - position.getY()) > 0.5
                || musician.distanceToSqr(Vec3.atBottomCenterOf(position)) > 2.25) return false;
        var hit = level.clip(new net.minecraft.world.level.ClipContext(
                musician.position().add(0, 0.5, 0), Vec3.atCenterOf(position),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, musician));
        return hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS || hit.getBlockPos().equals(position);
    }

    // A path can report arrival at an adjacent node while the performer is still off its mat.
    // Only use direct walking for the last two blocks, on the same level with a clear swept body.
    static boolean recenterStandingMusician(MusicianEntity musician, ServerLevel level, BlockPos seat) {
        var center=Vec3.atBottomCenterOf(seat);
        var delta=new Vec3(center.x-musician.getX(),0,center.z-musician.getZ());
        if (!musician.onGround() || Math.abs(musician.getY()-center.y)>0.25 || delta.lengthSqr()>4
                || !level.hasChunkAt(seat)) return false;
        for(int i=1;i<=8;i++) {
            var box=musician.getBoundingBox().move(delta.scale(i/8.0));
            if(!level.noCollision(musician,box.move(0,0.125,0))) return false;
            var floor=BlockPos.containing(musician.getX()+delta.x*i/8.0,musician.getY()-0.15,musician.getZ()+delta.z*i/8.0);
            if(level.getBlockState(floor).getCollisionShape(level,floor).isEmpty())return false;
        }
        musician.getNavigation().stop();
        musician.getMoveControl().setWantedPosition(center.x,musician.getY(),center.z,1.1);
        return true;
    }

    static boolean navigateExactly(MusicianEntity musician, BlockPos destination) {
        return musician.level().hasChunkAt(destination)
                && ((ShowPathNavigation) musician.getNavigation()).moveToShowPosition(java.util.Set.of(destination));
    }

    static boolean navigateAdjacent(MusicianEntity musician, ServerLevel level, BlockPos destination) {
        if (!level.hasChunkAt(destination)) return false;
        var candidates = new java.util.HashSet<BlockPos>();
        for (var direction : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            var neighbor = destination.relative(direction);
            // The approach may be a step above or below the seat or stand.
            for (int offset = -1; offset <= 1; offset++) {
                var candidate = neighbor.above(offset);
                if (!level.hasChunkAt(candidate)) continue;
                var ground = level.getBlockState(candidate.below()).getCollisionShape(level, candidate.below());
                var feet = level.getBlockState(candidate).getCollisionShape(level, candidate);
                var head = level.getBlockState(candidate.above()).getCollisionShape(level, candidate.above());
                // Never ask the pathfinder to reach a solid stage tile below the actual floor.
                if (!ground.isEmpty() && head.isEmpty()
                        && (feet.isEmpty() || feet.max(net.minecraft.core.Direction.Axis.Y) <= 0.125))
                    candidates.add(candidate);
            }
        }
        return ((ShowPathNavigation) musician.getNavigation()).moveToShowPosition(candidates);
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }
}
