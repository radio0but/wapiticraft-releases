package fr.wapiticraft.musicians;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** Durable show schedule, stored once in the Overworld's SavedData. It never starts a show. */
public final class ScheduledShowData extends SavedData {
    public static final String DATA_ID = "wapiticraft_musicians_scheduled_shows";
    public static final int MAX_RECONCILE_BATCH_SIZE = 128;
    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_DELAY_DAYS = 36_500;
    private static final Factory<ScheduledShowData> FACTORY = new Factory<>(ScheduledShowData::new,
            ScheduledShowData::load, null);

    private final Map<UUID, Show> byShowId = new LinkedHashMap<>();
    private final Map<UUID, UUID> showIdByContractId = new LinkedHashMap<>();
    private final Map<UUID, Long> sequenceByShowId = new LinkedHashMap<>();
    private final ArrayDeque<UUID> reconciliationQueue = new ArrayDeque<>();
    private final Set<UUID> queuedShowIds = new HashSet<>();
    private boolean queueInitialized;
    private boolean timeJumpSweepPending;
    private long pendingTimeJumpGameTick = Long.MIN_VALUE;
    private long handledTimeJumpGameTick = Long.MIN_VALUE;
    private long pendingTimeJumpSequenceCutoff = Long.MIN_VALUE;
    private long nextShowSequence;
    private int timeJumpSweepRemaining;

    public ScheduledShowData() {}

    /** Always anchors the durable schedule in the server's Overworld, regardless of caller dimension. */
    public static ScheduledShowData get(ServerLevel anyLevel) {
        return anyLevel.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_ID);
    }

    void claimDemoOwner(UUID owner) {
        boolean[] changed = {false};
        byShowId.replaceAll((id,show) -> {
            if (!show.ownerId().equals(DemoWorldOwnership.UNCLAIMED)) return show;
            changed[0]=true;
            return new Show(show.showId(),show.contractId(),owner,show.scheduledOverworldTick(),
                    show.delayDays(),show.createdAtOverworldTick(),show.status(),show.rescheduleReason(),show.observedOverworldTick());
        });
        if (changed[0]) setDirty();
    }

    public Optional<Show> find(UUID showId) {
        return Optional.ofNullable(byShowId.get(showId));
    }

    /** Copies of one contract resolve to the same record by carrying its canonical contract id. */
    public Optional<Show> findByContract(UUID canonicalContractId) {
        UUID showId = showIdByContractId.get(canonicalContractId);
        return showId == null ? Optional.empty() : find(showId);
    }

    /**
     * Idempotently creates the sole schedule for an original contract identity. A date already
     * reached/passed is stored as NEEDS_RESCHEDULE; this method never launches or starts anything.
     */
    public Show scheduleIfAbsent(UUID canonicalContractId, UUID ownerId, long scheduledOverworldTick,
                                 int delayDays, long createdAtOverworldTick) {
        requireId(canonicalContractId, "canonicalContractId");
        requireId(ownerId, "ownerId");
        if (delayDays < 0 || delayDays > MAX_DELAY_DAYS) throw new IllegalArgumentException("delayDays out of range");
        UUID existingId = showIdByContractId.get(canonicalContractId);
        if (existingId != null) return byShowId.get(existingId);

        Status status = scheduledOverworldTick <= createdAtOverworldTick
                ? Status.NEEDS_RESCHEDULE : Status.SCHEDULED;
        RescheduleReason reason = status == Status.SCHEDULED ? RescheduleReason.NONE : RescheduleReason.SCHEDULE_PASSED;
        long observed = status == Status.SCHEDULED ? -1L : createdAtOverworldTick;
        Show show = new Show(UUID.randomUUID(), canonicalContractId, ownerId, scheduledOverworldTick,
                delayDays, createdAtOverworldTick, status, reason, observed);
        byShowId.put(show.showId(), show);
        showIdByContractId.put(canonicalContractId, show.showId());
        sequenceByShowId.put(show.showId(), nextShowSequence++);
        if (status == Status.SCHEDULED) enqueue(show.showId());
        setDirty();
        return show;
    }

    private final Map<UUID, BandBookingPlan.Confirmed> bandPlans = new LinkedHashMap<>();
    private final java.util.Set<UUID> ephemeral = new java.util.HashSet<>();
    void markEphemeral(UUID contract){ephemeral.add(contract);}
    void dropEphemeral(UUID contract){
        if(!ephemeral.remove(contract))return;
        UUID id=showIdByContractId.remove(contract);
        if(id!=null){
            byShowId.remove(id);sequenceByShowId.remove(id);
            reconciliationQueue.remove(id);queuedShowIds.remove(id);
        }
        var plan=bandPlans.remove(contract);
        if(plan!=null)for(var member:plan.lineup()){
            var set=bandContractsByMusician.get(member.musician());
            if(set!=null){set.remove(contract);if(set.isEmpty())bandContractsByMusician.remove(member.musician());}
        }
        stageByContract.remove(contract);
        setDirty();
    }

    private final Map<UUID, LinkedHashSet<UUID>> bandContractsByMusician = new HashMap<>();
    record BandCall(Show show, BandBookingPlan.Assignment placement) {}
    // Only the running performance changes; the signed lineup stays frozen for rescheduling.
    private final Map<UUID,List<BandBookingPlan.Assignment>> liveLineups=new HashMap<>();
    List<BandBookingPlan.Assignment> liveLineup(BandBookingPlan.Confirmed plan){
        return liveLineups.getOrDefault(plan.contract(),plan.lineup());
    }
    boolean replaceLiveMember(BandBookingPlan.Confirmed plan,BandBookingPlan.Assignment missing,BandBookingPlan.Assignment replacement){
        var show=findByContract(plan.contract()).orElse(null);
        if(show==null||show.status()!=Status.STARTED||liveLineups.containsKey(plan.contract())
                ||hasBandBooking(replacement.musician())||!plan.lineup().contains(missing)
                ||missing.role()!=replacement.role()||!missing.position().equals(replacement.position()))return false;
        var lineup=new ArrayList<>(plan.lineup());lineup.set(lineup.indexOf(missing),replacement);
        liveLineups.put(plan.contract(),List.copyOf(lineup));
        bandContractsByMusician.computeIfAbsent(replacement.musician(),ignored->new LinkedHashSet<>()).add(plan.contract());
        return true;
    }
    void clearLiveLineup(UUID contract){
        var live=liveLineups.remove(contract);var original=bandPlans.get(contract);
        if(live==null||original==null)return;
        for(var a:live)if(original.lineup().stream().noneMatch(old->old.musician().equals(a.musician()))){
            var entries=bandContractsByMusician.get(a.musician());
            if(entries!=null){entries.remove(contract);if(entries.isEmpty())bandContractsByMusician.remove(a.musician());}
        }
    }
    boolean bandShowToday(UUID musician,long worldTick,long realMs){
        var ids=bandContractsByMusician.get(musician);if(ids==null)return false;
        for(var id:ids){
            var show=findByContract(id).orElse(null);if(show==null||stage(id)==null)continue;
            if(show.status()==Status.STARTED)return true;
            if(show.status()!=Status.SCHEDULED)continue;
            if(realZones.containsKey(id)){
                long remaining=show.scheduledOverworldTick()-realMs,within=Math.floorMod(worldTick,24000L);
                if(remaining>=-within*50&&remaining<(24000-within)*50)return true;
            }else if(Math.floorDiv(worldTick,24000L)==Math.floorDiv(show.scheduledOverworldTick(),24000L))return true;
        }return false;
    }

    private void indexBandPlan(BandBookingPlan.Confirmed plan) {
        bandPlans.put(plan.contract(), plan);
        for (var a : plan.lineup()) bandContractsByMusician.computeIfAbsent(a.musician(), ignored -> new LinkedHashSet<>())
                .add(plan.contract());
    }

    boolean hasBandBooking(UUID musician) {
        var contracts = bandContractsByMusician.get(musician);
        if (contracts == null) return false;
        for (UUID id : contracts) {
            var show = findByContract(id).orElse(null);
            if (show != null && (show.status() == Status.SCHEDULED || show.status() == Status.STARTED)) return true;
        }
        return false;
    }

    /** Returns only the next booking within call time, without rewriting a member's personal contract. */
    BandCall bandCall(UUID musician, UUID continuing, long worldTick, long realMs, boolean mounted) {
        var contracts = bandContractsByMusician.get(musician);
        if (contracts == null) return null;
        BandCall best = null;
        long earliest = Long.MAX_VALUE;
        for (UUID id : contracts) {
            if (continuing != null && !continuing.equals(id)) continue;
            var show = findByContract(id).orElse(null);
            if (show == null || stage(id) == null) continue;
            if (show.status() != Status.SCHEDULED && show.status() != Status.STARTED) continue;
            boolean real = realZones.containsKey(id);
            long remain = show.scheduledOverworldTick() - (real ? realMs : worldTick);
            if (show.status() == Status.SCHEDULED && (remain < (real && mounted ? -5_000L : 0)
                    || remain > (real ? 120_000L : 2_400L))) continue;
            long score = show.status() == Status.STARTED ? Long.MIN_VALUE : (real ? remain : remain * 50);
            if (score >= earliest) continue;
            var placement = liveLineup(bandPlans.get(id)).stream().filter(a -> a.musician().equals(musician)).findFirst().orElse(null);
            if (placement != null) {
                earliest = score;
                best = new BandCall(show, placement);
            }
        }
        return best;
    }

    Optional<BandBookingPlan.Confirmed> bandPlan(UUID contract) {
        return Optional.ofNullable(bandPlans.get(contract));
    }

    private boolean matchesBandWindow(Show show, BandBookingPlan.Confirmed plan) {
        boolean real = realZones.containsKey(show.contractId());
        return plan.window().start() == show.scheduledOverworldTick()
                && real == (plan.window().clock() == BandBookingPlan.Clock.REAL);
    }

    /** Store the accepted lineup and setlist with the canonical schedule, not in inventory copies. */
    boolean freezeBandPlan(UUID owner, BandBookingPlan.Confirmed plan) {
        var show = findByContract(plan.contract()).orElse(null);
        if (show == null || !show.ownerId().equals(owner) || show.status() != Status.SCHEDULED
                || !matchesBandWindow(show, plan) || bandPlans.containsKey(plan.contract())) return false;
        var musicians = plan.lineup().stream().map(BandBookingPlan.Assignment::musician)
                .collect(java.util.stream.Collectors.toSet());
        for (var reserved : bandPlans.values()) {
            var other = findByContract(reserved.contract()).orElse(null);
            if (other == null || (other.status() != Status.STARTED && other.status() != Status.SCHEDULED)) continue;
            if (other.status() == Status.STARTED || plan.window().overlaps(reserved.window())) {
                if (reserved.lineup().stream().anyMatch(a -> musicians.contains(a.musician()))) return false;
            }
        }
        indexBandPlan(plan);
        setDirty();
        return true;
    }

    private final java.util.Set<UUID> warpShows = new java.util.HashSet<>();

    boolean hasWarpTime(UUID contract) { return warpShows.contains(contract); }

    boolean toggleWarpTime(UUID contract, UUID owner) {
        var show = findByContract(contract).orElse(null);
        if (show == null || !show.ownerId().equals(owner) || show.status() == Status.STARTED) return false;
        if (!warpShows.remove(contract)) warpShows.add(contract);
        setDirty();
        return true;
    }

    private final java.util.Set<UUID> liveShows = new java.util.HashSet<>();

    boolean isLive(UUID contract) { return liveShows.contains(contract); }

    boolean setLive(UUID contract, UUID owner) {
        var show = findByContract(contract).orElse(null);
        if (show == null || !show.ownerId().equals(owner) || show.status() == Status.STARTED || bandPlans.containsKey(contract)) return false;
        liveShows.add(contract);
        setDirty();
        return true;
    }

    private final java.util.Map<UUID, String> midiFiles = new java.util.HashMap<>();

    private final java.util.Map<UUID, Integer> liveMinutes = new java.util.HashMap<>();

    boolean setLiveMinutes(UUID contract, UUID owner, int minutes) {
        var show = findByContract(contract).orElse(null);
        if (minutes < 1 || minutes > 1440 || show == null || !show.ownerId().equals(owner)
                || show.status() == Status.STARTED || !isLive(contract)) return false;
        liveMinutes.put(contract, minutes);
        setDirty();
        return true;
    }

    int liveMinutes(UUID contract) { return liveMinutes.getOrDefault(contract, 0); }

    String midiFile(UUID contract) { return midiFiles.getOrDefault(contract, ""); }

    boolean setMidiFile(UUID contract, UUID owner, String name) {
        var show = findByContract(contract).orElse(null);
        if (show == null || !show.ownerId().equals(owner) || show.status() == Status.STARTED || bandPlans.containsKey(contract)) return false;
        liveShows.remove(contract);
        midiFiles.put(contract, name);
        setDirty();
        return true;
    }

    void failPlayback(UUID contract) {
        findByContract(contract).filter(show -> show.status() == Status.STARTED)
                .ifPresent(show -> markNeedsReschedule(show.showId(), RescheduleReason.PLAYBACK_UNAVAILABLE,
                        show.observedOverworldTick()));
    }

    void finishPlayback(UUID contract) {
        endPlayback(contract, Status.FINISHED);
    }

    void shortenPlayback(UUID contract) {
        endPlayback(contract, Status.SHORTENED);
    }

    private void endPlayback(UUID contract, Status status) {
        var show = findByContract(contract).orElse(null);
        if (show == null || show.status() != Status.STARTED) return;
        byShowId.put(show.showId(), new Show(show.showId(), contract, show.ownerId(), show.scheduledOverworldTick(),
                show.delayDays(), show.createdAtOverworldTick(), status, RescheduleReason.NONE,
                show.observedOverworldTick()));
        setDirty();
    }

    private final java.util.Map<UUID, java.time.ZoneId> realZones = new java.util.HashMap<>();

    RealShowTime realTime(Show show) {
        var zone = realZones.get(show.contractId());
        return zone == null ? null : new RealShowTime(show.scheduledOverworldTick(), zone);
    }

    void useRealTime(Show show, java.time.ZoneId zone) {
        realZones.put(show.contractId(), zone);
        reconciliationQueue.remove(show.showId());
        queuedShowIds.remove(show.showId());
        setDirty();
    }

    void useMinecraftTime(Show show) {
        if (realZones.remove(show.contractId()) != null) {
            if (show.status() == Status.SCHEDULED) enqueue(show.showId());
            setDirty();
        }
    }

    void expireRealShows(long now) {
        for (var contract : realZones.keySet()) {
            var show = findByContract(contract).orElse(null);
            if (show != null && show.status() == Status.SCHEDULED && now - show.scheduledOverworldTick() > 5000)
                markNeedsReschedule(show.showId(), RescheduleReason.SCHEDULE_PASSED, now);
        }
    }

    List<Show> upcomingBandShows(long worldTick,long realMs) {
        var selected=new java.util.ArrayList<Show>();
        for(var plan:bandPlans.values()){
            var show=findByContract(plan.contract()).orElse(null);
            if(show==null||show.status()!=Status.SCHEDULED||stage(show.contractId())==null)continue;
            boolean real=realZones.containsKey(show.contractId());
            long delta=show.scheduledOverworldTick()-(real?realMs:worldTick);
            if(delta>=-5_000L&&delta<=(real?25_000L:500L))selected.add(show);
        }
        return List.copyOf(selected);
    }

    boolean startBandAt(UUID id,long tick) { return startAt(id,tick,true); }

    boolean startAt(UUID contract,long tick) { return startAt(contract,tick,false); }

    private boolean startAt(UUID contract, long tick,boolean band) {
        Show show = findByContract(contract).orElse(null);
        if (show == null || show.status() != Status.SCHEDULED || stage(contract) == null
                || bandPlans.containsKey(contract)!=band) return false;
        boolean real = realZones.containsKey(contract);
        long elapsed = tick - show.scheduledOverworldTick();
        if (elapsed < 0 || elapsed > (real ? 5000 : (band?2:0)) || (!real && timeJumpSweepPending)) return false;
        reconciliationQueue.remove(show.showId());
        queuedShowIds.remove(show.showId());
        byShowId.put(show.showId(), new Show(show.showId(), show.contractId(), show.ownerId(),
                show.scheduledOverworldTick(), show.delayDays(), show.createdAtOverworldTick(),
                Status.STARTED, RescheduleReason.NONE, tick));
        setDirty();
        return true;
    }

    boolean preemptForEncore(UUID contract,long observedOverworldTick){
        var show=findByContract(contract).orElse(null);
        return show!=null&&show.status()==Status.SCHEDULED&&!ephemeral.contains(contract)
            &&markNeedsReschedule(show.showId(),RescheduleReason.SLOT_TAKEN,observedOverworldTick).isPresent();
    }

    boolean cancel(UUID contract, UUID owner) {
        Show show = findByContract(contract).orElse(null);
        if (show == null || !show.ownerId().equals(owner) || show.status() == Status.CANCELLED) return false;
        if (timeJumpSweepPending && queuedShowIds.contains(show.showId()) && show.status() == Status.SCHEDULED
                && sequenceByShowId.getOrDefault(show.showId(), Long.MAX_VALUE) <= pendingTimeJumpSequenceCutoff)
            timeJumpSweepRemaining = Math.max(0, timeJumpSweepRemaining - 1);
        reconciliationQueue.remove(show.showId());
        queuedShowIds.remove(show.showId());
        byShowId.put(show.showId(), new Show(show.showId(), show.contractId(), show.ownerId(),
                show.scheduledOverworldTick(), show.delayDays(), show.createdAtOverworldTick(),
                Status.CANCELLED, RescheduleReason.NONE, -1L));
        setDirty();
        return true;
    }

    /** Marks a schedule for operator review only; there is deliberately no start/launch operation here. */
    public Optional<Show> markNeedsReschedule(UUID showId, RescheduleReason reason,
                                               long observedOverworldTick) {
        Show old = byShowId.get(showId);
        if (old == null) return Optional.empty();
        if (reason == null || reason == RescheduleReason.NONE)
            throw new IllegalArgumentException("A reschedule reason is required");
        if (old.status() == Status.NEEDS_RESCHEDULE && old.rescheduleReason() == reason)
            return Optional.of(old);
        if (timeJumpSweepPending && !realZones.containsKey(old.contractId()) && old.status() == Status.SCHEDULED
                && sequenceByShowId.getOrDefault(showId, Long.MAX_VALUE) <= pendingTimeJumpSequenceCutoff)
            timeJumpSweepRemaining = Math.max(0, timeJumpSweepRemaining - 1);
        Show updated = new Show(old.showId(), old.contractId(), old.ownerId(), old.scheduledOverworldTick(),
                old.delayDays(), old.createdAtOverworldTick(), Status.NEEDS_RESCHEDULE, reason,
                observedOverworldTick);
        if (!updated.equals(old)) {
            byShowId.put(showId, updated);
            if (old.status() == Status.SCHEDULED) {
                reconciliationQueue.remove(showId);
                queuedShowIds.remove(showId);
            }
            setDirty();
        }
        return Optional.of(updated);
    }

    /** Preserve the signed lineup/setlist while reserving a new, conflict-checked window. */
    Optional<Show> rescheduleBand(UUID showId,UUID owner,long when,int delay,long now,BandBookingPlan.Clock clock){
        var old=byShowId.get(showId);
        if(old==null||!old.ownerId().equals(owner)||when<=now||
            (old.status()!=Status.SCHEDULED&&old.status()!=Status.NEEDS_RESCHEDULE))return Optional.empty();
        var plan=bandPlans.get(old.contractId());
        if(plan==null||plan.window().clock()!=clock)return Optional.empty();
        var next=new BandBookingPlan.Window(clock,when,Math.addExact(when,plan.window().end()-plan.window().start()));
        var members=plan.lineup().stream().map(BandBookingPlan.Assignment::musician)
            .collect(java.util.stream.Collectors.toSet());
        for(var other:bandPlans.values()){
            if(other.contract().equals(plan.contract()))continue;
            var state=findByContract(other.contract()).orElse(null);
            if(state==null||(state.status()!=Status.SCHEDULED&&state.status()!=Status.STARTED))continue;
            if((state.status()==Status.STARTED||next.overlaps(other.window()))&&
                other.lineup().stream().anyMatch(a->members.contains(a.musician())))return Optional.empty();
        }
        var updated=reschedule(showId,owner,when,delay,now,true);
        if(updated.isPresent()){
            indexBandPlan(new BandBookingPlan.Confirmed(plan.contract(),plan.band(),plan.performer(),next,
                plan.lineup(),plan.setlistTitle(),plan.tracks()));
            setDirty();
        }
        return updated;
    }

    /** Reschedules the same event; showId and canonical contract identity are never replaced. */
    public Optional<Show> reschedule(UUID showId, UUID ownerId, long newScheduledOverworldTick,
                                     int newDelayDays, long observedOverworldTick) {
        return reschedule(showId,ownerId,newScheduledOverworldTick,newDelayDays,observedOverworldTick,false);
    }

    private Optional<Show> reschedule(UUID showId,UUID ownerId,long newScheduledOverworldTick,
                                     int newDelayDays,long observedOverworldTick,boolean band){
        Show old=byShowId.get(showId);
        if(old==null||!old.ownerId().equals(ownerId)||bandPlans.containsKey(old.contractId())!=band)return Optional.empty();
        if (newDelayDays < 0 || newDelayDays > MAX_DELAY_DAYS)
            throw new IllegalArgumentException("newDelayDays out of range");
        Status status = newScheduledOverworldTick <= observedOverworldTick
                ? Status.NEEDS_RESCHEDULE : Status.SCHEDULED;
        RescheduleReason reason = status == Status.SCHEDULED
                ? RescheduleReason.NONE : RescheduleReason.SCHEDULE_PASSED;
        Show updated = new Show(old.showId(), old.contractId(), old.ownerId(), newScheduledOverworldTick,
                newDelayDays, old.createdAtOverworldTick(), status, reason,
                status == Status.SCHEDULED ? -1L : observedOverworldTick);
        if (updated.equals(old)) return Optional.of(old);
        if (timeJumpSweepPending && !realZones.containsKey(old.contractId()) && old.status() == Status.SCHEDULED
                && sequenceByShowId.getOrDefault(showId, Long.MAX_VALUE) <= pendingTimeJumpSequenceCutoff)
            timeJumpSweepRemaining = Math.max(0, timeJumpSweepRemaining - 1);
        byShowId.put(showId, updated);
        sequenceByShowId.put(showId, nextShowSequence++);
        reconciliationQueue.remove(showId);
        queuedShowIds.remove(showId);
        if (status == Status.SCHEDULED) enqueue(showId);
        setDirty();
        return Optional.of(updated);
    }

    /**
     * Periodically reviews scheduled records on the server without needing a GUI or loaded venue.
     * Work is capped by maxEntries; no chunks are read or loaded. ETA-only clock uncertainty keeps
     * the record scheduled. Time jumps and reached dates become durable reschedule requests.
     */
    public int reconcileScheduled(ConcertClock clock, ConcertClock.Snapshot now, int maxEntries) {
        if (maxEntries <= 0) return 0;
        int budget = Math.min(maxEntries, MAX_RECONCILE_BATCH_SIZE);
        initializeQueue();
        long jumpGameTick = now.lastTimeJumpGameTick();
        if (jumpGameTick > handledTimeJumpGameTick && jumpGameTick != pendingTimeJumpGameTick) {
            timeJumpSweepPending = true;
            pendingTimeJumpGameTick = jumpGameTick;
            pendingTimeJumpSequenceCutoff = nextShowSequence - 1L;
            timeJumpSweepRemaining = reconciliationQueue.size();
            setDirty();
        }
        if (timeJumpSweepPending && timeJumpSweepRemaining == 0) {
            finishTimeJumpSweep(clock);
            return 0;
        }

        int inspected = 0;
        while (inspected < budget && !reconciliationQueue.isEmpty()) {
            if (timeJumpSweepPending && timeJumpSweepRemaining == 0) break;
            UUID showId = reconciliationQueue.removeFirst();
            queuedShowIds.remove(showId);
            inspected++;
            if (timeJumpSweepPending
                    && sequenceByShowId.getOrDefault(showId, Long.MAX_VALUE) > pendingTimeJumpSequenceCutoff) {
                enqueue(showId);
                break;
            }
            Show show = byShowId.get(showId);
            if (show == null || show.status() != Status.SCHEDULED) continue;
            if (timeJumpSweepPending) {
                markNeedsReschedule(showId, RescheduleReason.TIME_JUMPED, now.currentOverworldTick());
            } else {
                clock.assessAndRecord(this, show, now);
            }
            Show after = byShowId.get(showId);
            if (after != null && after.status() == Status.SCHEDULED) enqueue(showId);
        }
        if (timeJumpSweepPending && timeJumpSweepRemaining == 0) finishTimeJumpSweep(clock);
        return inspected;
    }

    private void finishTimeJumpSweep(ConcertClock clock) {
        handledTimeJumpGameTick = pendingTimeJumpGameTick;
        timeJumpSweepPending = false;
        pendingTimeJumpGameTick = Long.MIN_VALUE;
        pendingTimeJumpSequenceCutoff = Long.MIN_VALUE;
        timeJumpSweepRemaining = 0;
        setDirty();
        clock.acknowledgeTimeJump(handledTimeJumpGameTick);
    }

    private void initializeQueue() {
        if (queueInitialized) return;
        queueInitialized = true;
        byShowId.values().stream().filter(show -> show.status() == Status.SCHEDULED && !realZones.containsKey(show.contractId()))
                .sorted(Comparator.comparingLong(show -> sequenceByShowId.getOrDefault(show.showId(), Long.MAX_VALUE)))
                .forEach(show -> enqueue(show.showId()));
    }

    private void enqueue(UUID showId) {
        if (queuedShowIds.add(showId)) reconciliationQueue.addLast(showId);
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        var stages = new CompoundTag();
        stageByContract.forEach((id, pos) -> { if(!ephemeral.contains(id))stages.putLong(id.toString(),pos.asLong()); });
        tag.put("Stages", stages);
        var names = new CompoundTag();
        stageNames.forEach((pos, name) -> names.putString(Long.toString(pos.asLong()), name));
        tag.put("StageNames", names);
        tag.putInt("SchemaVersion", SCHEMA_VERSION);
        ListTag shows = new ListTag();
        for (Show show : byShowId.values()) {
            if(ephemeral.contains(show.contractId()))continue;
            CompoundTag item = new CompoundTag();
            item.putUUID("ShowId", show.showId());
            item.putUUID("ContractId", show.contractId());
            item.putUUID("OwnerId", show.ownerId());
            item.putLong("ScheduledOverworldTick", show.scheduledOverworldTick());
            item.putInt("DelayDays", show.delayDays());
            item.putLong("CreatedAtOverworldTick", show.createdAtOverworldTick());
            item.putString("Status", show.status().name());
            var bandPlan = bandPlans.get(show.contractId());
            if (bandPlan != null) item.put("BandPlan", BandBookingPlan.write(bandPlan));
            if (hasWarpTime(show.contractId())) item.putBoolean("WarpTime", true);
            if (liveMinutes(show.contractId()) > 0) item.putInt("LiveMinutes", liveMinutes(show.contractId()));
            if (isLive(show.contractId())) item.putBoolean("Live", true);
            if (!midiFile(show.contractId()).isEmpty()) item.putString("MidiFile", midiFile(show.contractId()));
            var zone = realZones.get(show.contractId());
            if (zone != null) item.putString("RealZone", zone.getId());
            item.putString("RescheduleReason", show.rescheduleReason().name());
            item.putLong("ObservedOverworldTick", show.observedOverworldTick());
            item.putLong("OrderSequence", sequenceByShowId.getOrDefault(show.showId(), 0L));
            shows.add(item);
        }
        tag.put("Shows", shows);
        tag.putBoolean("TimeJumpSweepPending", timeJumpSweepPending);
        tag.putLong("PendingTimeJumpGameTick", pendingTimeJumpGameTick);
        tag.putLong("HandledTimeJumpGameTick", handledTimeJumpGameTick);
        tag.putLong("PendingTimeJumpSequenceCutoff", pendingTimeJumpSequenceCutoff);
        tag.putLong("NextShowSequence", nextShowSequence);
        tag.putInt("TimeJumpSweepRemaining", timeJumpSweepRemaining);
        return tag;
    }

    private final java.util.Map<net.minecraft.core.BlockPos, String> stageNames = new java.util.HashMap<>();

    java.util.Map<net.minecraft.core.BlockPos, String> stageNames() { return java.util.Map.copyOf(stageNames); }

    void nameStage(java.util.List<net.minecraft.core.BlockPos> tiles, String name) {
        tiles.forEach(stageNames::remove);
        stageNames.put(tiles.getFirst(), name);
        setDirty();
    }

    java.util.List<Show> stageBookings(java.util.List<net.minecraft.core.BlockPos> tiles) {
        var positions = new java.util.HashSet<>(tiles);
        return byShowId.values().stream().filter(show -> !ephemeral.contains(show.contractId()) && positions.contains(stage(show.contractId()))
                && (show.status() == Status.SCHEDULED || show.status() == Status.STARTED)).toList();
    }

    private final java.util.Map<UUID, net.minecraft.core.BlockPos> stageByContract = new java.util.HashMap<>();

    net.minecraft.core.BlockPos stage(UUID contract) {
        return stageByContract.get(contract);
    }

    boolean setStage(UUID contract, UUID owner, net.minecraft.core.BlockPos stage) {
        var show = findByContract(contract).orElse(null);
        if (show == null || !show.ownerId().equals(owner) || show.status() != Status.SCHEDULED || bandPlans.containsKey(contract)) return false;
        stageByContract.put(contract, stage.immutable());
        setDirty();
        return true;
    }

    static ScheduledShowData load(CompoundTag tag, HolderLookup.Provider provider) {
        ScheduledShowData data = new ScheduledShowData();
        var names = tag.getCompound("StageNames");
        for (String key : names.getAllKeys()) {
            try {
                data.stageNames.put(net.minecraft.core.BlockPos.of(Long.parseLong(key)), names.getString(key));
            } catch (NumberFormatException ignored) {
                // Ignore a malformed stage position.
            }
        }
        var stages = tag.getCompound("Stages");
        for (String key : stages.getAllKeys()) {
            try {
                data.stageByContract.put(UUID.fromString(key), net.minecraft.core.BlockPos.of(stages.getLong(key)));
            } catch (IllegalArgumentException ignored) {
                // Skip malformed contract IDs.
            }
        }
        data.timeJumpSweepPending = tag.getBoolean("TimeJumpSweepPending");
        data.pendingTimeJumpGameTick = tag.getLong("PendingTimeJumpGameTick");
        data.handledTimeJumpGameTick = tag.getLong("HandledTimeJumpGameTick");
        data.pendingTimeJumpSequenceCutoff = tag.getLong("PendingTimeJumpSequenceCutoff");
        data.nextShowSequence = Math.max(0L, tag.getLong("NextShowSequence"));
        data.timeJumpSweepRemaining = Math.max(0, tag.getInt("TimeJumpSweepRemaining"));
        ListTag shows = tag.getList("Shows", Tag.TAG_COMPOUND);
        for (int i = 0; i < shows.size(); i++) {
            CompoundTag item = shows.getCompound(i);
            if (!item.hasUUID("ShowId") || !item.hasUUID("ContractId") || !item.hasUUID("OwnerId")) continue;
            try {
                Show show = new Show(item.getUUID("ShowId"), item.getUUID("ContractId"), item.getUUID("OwnerId"),
                        item.getLong("ScheduledOverworldTick"), clampDelay(item.getInt("DelayDays")),
                        item.getLong("CreatedAtOverworldTick"), Status.valueOf(item.getString("Status")),
                        RescheduleReason.valueOf(item.getString("RescheduleReason")),
                        item.getLong("ObservedOverworldTick"));
                // Enforce one durable show per original contract, even if a malformed save duplicates entries.
                if (data.byShowId.containsKey(show.showId()) || data.showIdByContractId.containsKey(show.contractId())) continue;
                if (item.contains("RealZone")) {
                    try {
                        data.realZones.put(show.contractId(), java.time.ZoneId.of(item.getString("RealZone")));
                    } catch (java.time.DateTimeException invalidZone) {
                        continue;
                    }
                }
                if (item.contains("MidiFile")) {
                    data.midiFiles.put(show.contractId(), item.getString("MidiFile"));
                    if (show.status() == Status.STARTED)
                        show = new Show(show.showId(), show.contractId(), show.ownerId(), show.scheduledOverworldTick(),
                                show.delayDays(), show.createdAtOverworldTick(), Status.NEEDS_RESCHEDULE,
                                RescheduleReason.PLAYBACK_UNAVAILABLE, show.observedOverworldTick());
                }
                if (item.getBoolean("WarpTime")) data.warpShows.add(show.contractId());
                if (item.getInt("LiveMinutes") > 0 && item.getInt("LiveMinutes") <= 1440)
                    data.liveMinutes.put(show.contractId(), item.getInt("LiveMinutes"));
                if (item.getBoolean("Live")) {
                    data.liveShows.add(show.contractId());
                    if (show.status() == Status.STARTED)
                        show = new Show(show.showId(), show.contractId(), show.ownerId(), show.scheduledOverworldTick(),
                                show.delayDays(), show.createdAtOverworldTick(), Status.NEEDS_RESCHEDULE,
                                RescheduleReason.PLAYBACK_UNAVAILABLE, show.observedOverworldTick());
                }
                if (item.contains("BandPlan", Tag.TAG_COMPOUND)) {
                    try {
                        var plan = BandBookingPlan.read(show.contractId(), item.getCompound("BandPlan"));
                        if (!data.matchesBandWindow(show, plan)) throw new IllegalArgumentException("booking_window");
                        data.indexBandPlan(plan);
                        if (show.status() == Status.STARTED)
                            show = new Show(show.showId(), show.contractId(), show.ownerId(), show.scheduledOverworldTick(),
                                    show.delayDays(), show.createdAtOverworldTick(), Status.NEEDS_RESCHEDULE,
                                    RescheduleReason.PLAYBACK_UNAVAILABLE, show.observedOverworldTick());
                    } catch (IllegalArgumentException ignored) {
                        if (show.status() == Status.SCHEDULED || show.status() == Status.STARTED)
                            show = new Show(show.showId(), show.contractId(), show.ownerId(), show.scheduledOverworldTick(),
                                    show.delayDays(), show.createdAtOverworldTick(), Status.NEEDS_RESCHEDULE,
                                    RescheduleReason.PLAYBACK_UNAVAILABLE, show.observedOverworldTick());
                    }
                }
                data.byShowId.put(show.showId(), show);
                data.showIdByContractId.put(show.contractId(), show.showId());
                long sequence = item.contains("OrderSequence")
                        ? Math.max(0L, item.getLong("OrderSequence")) : data.nextShowSequence;
                data.sequenceByShowId.put(show.showId(), sequence);
                data.nextShowSequence = Math.max(data.nextShowSequence, sequence + 1L);
            } catch (IllegalArgumentException ignored) {
                // Skip malformed enum/value entries without preventing other schedules from loading.
            }
        }
        data.initializeQueue();
        if (data.timeJumpSweepPending && !tag.contains("TimeJumpSweepRemaining"))
            data.timeJumpSweepRemaining = data.reconciliationQueue.size();
        return data;
    }

    static int showCount(ScheduledShowData data) { return data.byShowId.size(); }

    private static int clampDelay(int days) { return Math.max(0, Math.min(MAX_DELAY_DAYS, days)); }
    private static void requireId(UUID id, String name) {
        if (id == null) throw new IllegalArgumentException(name + " must not be null");
    }

    public enum Status { SCHEDULED, NEEDS_RESCHEDULE, CANCELLED, STARTED, FINISHED, SHORTENED }
    public enum RescheduleReason { NONE, TIME_JUMPED, SCHEDULE_PASSED, PLAYBACK_UNAVAILABLE, SLOT_TAKEN }

    public record Show(UUID showId, UUID contractId, UUID ownerId, long scheduledOverworldTick,
                       int delayDays, long createdAtOverworldTick, Status status,
                       RescheduleReason rescheduleReason, long observedOverworldTick) {
        public Show {
            requireId(showId, "showId");
            requireId(contractId, "contractId");
            requireId(ownerId, "ownerId");
            if (delayDays < 0 || delayDays > MAX_DELAY_DAYS) throw new IllegalArgumentException("delayDays out of range");
            if (status == null || rescheduleReason == null) throw new IllegalArgumentException("status/reason required");
            if (status == Status.SCHEDULED && rescheduleReason != RescheduleReason.NONE)
                throw new IllegalArgumentException("Scheduled show cannot carry a reschedule reason");
            if (status == Status.NEEDS_RESCHEDULE && rescheduleReason == RescheduleReason.NONE)
                throw new IllegalArgumentException("Reschedule-needed show requires a reason");
        }
    }
}
