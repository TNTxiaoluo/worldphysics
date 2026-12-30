package dev.worldphysics;

import dev.worldphysics.joml.Vector3d;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Breaks what sticks out too far or carries too much.
 * <p>
 * The blocks are looked at as vertical runs. Runs that reach the ground are firm, all others hand their weight
 * sideways to their neighbours until it arrives at a firm one. Each contact on the way has to stand the bending
 * moment of everything beyond it, and grows stronger with the square of its height, like a real beam.
 */
final class Stress {
    private static final double[] NOTCHED = {1.0 / 6, 1.0 / 24, 1.0 / 120, 1.0 / 120};
    private static final int MAX_RUNS = 3000;
    /** Blocks in one analysis. Terrain above large caves reaches this and stays as it is. */
    private static final int MAX_SIZE = 10_000;
    private static final int MAX_ROUNDS = 60;
    /** So many blocks straight down count as ground. */
    private static final int DEEP = 80;
    private static final int MAX_HEIGHT = 64;
    /** Terrain above caves: thick on all four sides, so it carries itself. */
    private static final int MASSIF = 6;
    /** Thicker contacts never break. */
    private static final int THICK = 16;

    interface Collapse {
        void accept(List<BlockPos> blocks, BlockPos start, BlockPos cause, Vector3d lean);
    }

    /** A place where the blocks no longer hold together. */
    interface Fracture {
        boolean separates(int x, int y, int z, int dx, int dy, int dz);
    }

    private static final class Run {
        private final int x;
        private final int z;
        private final int lo;
        private final int hi;
        private boolean firm;
        private double weight = -1;
        private List<Joint> joints;
        private double cost;
        private double load;
        private double loadX;
        private double loadZ;

        private Run(final int x, final int z, final int lo, final int hi, final boolean firm) {
            this.x = x;
            this.z = z;
            this.lo = lo;
            this.hi = hi;
            this.firm = firm;
        }
    }

    /** The contact of a run with one of its neighbours. */
    private static final class Joint {
        private final Run from, to;
        private final int lo, height;
        private final double capacity;

        private Joint(final Run from, final Run to, final int lo, final int height, final double capacity) {
            this.from = from;
            this.to = to;
            this.lo = lo;
            this.height = height;
            this.capacity = capacity;
        }

        private double length() {
            return 1 + 1.0 / (this.height * this.height);
        }
    }

    /** Weight that arrives at a firm run. */
    private static final class Arrival {
        private final Run pillar;
        private final int lo;
        private final double load, x, z;

        private Arrival(final Run pillar, final int lo, final double load, final double x, final double z) {
            this.pillar = pillar;
            this.lo = lo;
            this.load = load;
            this.x = x;
            this.z = z;
        }
    }

    private static final class Break {
        private final double ratio;
        private final Joint joint;
        private final BlockPos section;
        private final Vector3d lean;

        private Break(final double ratio, final Joint joint, final BlockPos section, final Vector3d lean) {
            this.ratio = ratio;
            this.joint = joint;
            this.section = section;
            this.lean = lean;
        }
    }

    private final WorldServer level;
    private SupportFinder world;
    private final Collapse collapse;
    private final Long2ObjectOpenHashMap<List<Run>> columns = new Long2ObjectOpenHashMap<>();
    private final Set<Run> done = new HashSet<>();
    private final Map<IBlockState, Boolean> solid = new IdentityHashMap<>();
    private final Map<IBlockState, Double> masses = new IdentityHashMap<>();

    Stress(final WorldServer level, final Collapse collapse) {
        this.level = level;
        this.collapse = collapse;
        this.world = new SupportFinder(level, Config.maxBlocks);
    }

    /** Bending moment (mass times blocks) that a single block of this material stands. A log weighs 0.5, dirt 1, stone 2, metal 4. */
    static double strength(final WorldServer level, final BlockPos pos, final IBlockState state) {
        return strength(state, SlantedBlock.source(level, pos, state));
    }

    /** @param source the original block of a cut one, or null */
    static double strength(final IBlockState state, final IBlockState source) {
        if (state.getBlock() instanceof SlantedBlock) {
            return (source != null ? strength(source, null) : ((SlantedBlock) state.getBlock()).log ? 36 : 25) * NOTCHED[SlantedBlock.total(state) - 1];
        }
        final Kind kind = Kind.of(state);
        if (kind.hardness < 0 && !kind.machine) {
            return 1.0E9; // bedrock and the like
        }
        if (kind.strong || kind.machine) {
            return 150;
        }
        if (kind.log) {
            return 36;
        }
        if (kind.glass || kind.ice) {
            return 8;
        }
        if (kind.tool == Kind.Tool.SHOVEL) {
            return 3;
        }
        return kind.tool == Kind.Tool.NONE ? 5 : 25;
    }
    void check(final BlockPos changed) {
        this.checkAt(changed);
        for (final EnumFacing direction : EnumFacing.values()) {
            this.checkAt(changed.offset(direction));
        }
    }

    /** Forgets everything known about the blocks after some of them fell. */
    private void reset() {
        this.world = new SupportFinder(this.level, Config.maxBlocks);
        this.columns.clear();
        this.done.clear();
        this.solid.clear();
        this.masses.clear();
    }

    private void checkAt(final BlockPos pos) {
        final Run run = this.runAt(pos.getX(), pos.getY(), pos.getZ());
        if (run == null || !this.done.add(run)) {
            return;
        }
        if (!run.firm) {
            this.analyse(run);
            return;
        }
        for (final Joint joint : this.joints(run)) {
            if (!joint.to.firm && this.done.add(joint.to) && this.analyse(joint.to)) {
                return;
            }
        }
    }

    private boolean carries(final int x, final int y, final int z) {
        final IBlockState state = this.world.state(x, y, z);
        if (state == null || Kind.of(state).air) {
            return false;
        }
        // The answer hardly ever depends on the place, and terrain consists of few kinds of blocks.
        return this.solid.computeIfAbsent(state, s -> this.world.carries(s, new BlockPos(x, y, z)));
    }

    private Run runAt(final int x, final int y, final int z) {
        final List<Run> column = this.columns.computeIfAbsent((long) x << 32 | z & 0xFFFFFFFFL, k -> new ArrayList<>(2));
        for (final Run run : column) {
            if (y >= run.lo && y <= run.hi) {
                return run;
            }
        }
        if (!this.carries(x, y, z)) {
            return null;
        }
        boolean firm = false;
        int lo = y;
        while (true) {
            final BlockPos pos = new BlockPos(x, lo, z);
            if (y - lo >= DEEP || lo <= 0 || this.world.isAnchor(this.world.state(x, lo, z), pos)) {
                firm = true;
                break;
            }
            if (!this.carries(x, lo - 1, z) || SlantedBlock.severed(this.world.state(x, lo - 1, z)) && this.upright(x, lo - 1, z)) {
                break;
            }
            lo--;
        }
        int hi = y;
        while (hi - y < MAX_HEIGHT && this.carries(x, hi + 1, z) && !(SlantedBlock.severed(this.world.state(x, hi, z)) && this.upright(x, hi, z))) {
            hi++;
        }
        final Run run = new Run(x, z, lo, hi, firm);
        column.add(run);
        if (!firm && hi - lo + 1 >= MASSIF) {
            run.firm = this.isMassif(run);
        }
        return run;
    }

    private boolean upright(final int x, final int y, final int z) {
        return ((SlantedBlock) this.world.state(x, y, z).getBlock()).axis == EnumFacing.Axis.Y;
    }

    private boolean isMassif(final Run run) {
        for (final EnumFacing side : EnumFacing.HORIZONTALS) {
            int longest = 0;
            int length = 0;
            for (int y = run.lo; y <= run.hi && longest < MASSIF; y++) {
                final IBlockState state = this.world.state(run.x + side.getXOffset(), y, run.z + side.getZOffset());
                length = state == null || this.carries(run.x + side.getXOffset(), y, run.z + side.getZOffset()) ? length + 1 : 0;
                longest = Math.max(longest, length);
            }
            if (longest < MASSIF) {
                return false;
            }
        }
        return true;
    }

    private List<Joint> joints(final Run run) {
        if (run.joints != null) {
            return run.joints;
        }
        run.joints = new ArrayList<>();
        for (final EnumFacing side : EnumFacing.HORIZONTALS) {
            final int x = run.x + side.getXOffset();
            final int z = run.z + side.getZOffset();
            for (int y = run.lo; y <= run.hi; y++) {
                if (this.world.state(x, y, z) == null) {
                    // Unknown territory holds.
                    final Run unknown = new Run(x, z, run.lo, run.hi, true);
                    unknown.joints = Collections.emptyList();
                    run.joints.add(new Joint(run, unknown, run.lo, THICK + 1, Double.MAX_VALUE));
                    break;
                }
                final Run other = this.runAt(x, y, z);
                if (other == null) {
                    continue;
                }
                final int top = Math.min(run.hi, other.hi);
                final int height = top - y + 1;
                double strength = 0;
                for (int i = y; i <= top && height <= THICK; i++) {
                    final BlockPos a = new BlockPos(run.x, i, run.z);
                    final BlockPos b = new BlockPos(x, i, z);
                    strength += Math.min(strength(this.level, a, this.level.getBlockState(a)), strength(this.level, b, this.level.getBlockState(b)));
                }
                run.joints.add(new Joint(run, other, y, Math.min(height, THICK + 1), height > THICK ? Double.MAX_VALUE : strength * height * Config.strength));
                y = top;
            }
        }
        return run.joints;
    }

    /** A free-standing part of a pillar, which can break off by itself. */
    private boolean isSlender(final Run pillar, final int y) {
        if (y < pillar.lo || y >= pillar.hi) {
            return false;
        }
        for (final EnumFacing side : EnumFacing.HORIZONTALS) {
            final int x = pillar.x + side.getXOffset();
            final int z = pillar.z + side.getZOffset();
            if (this.world.state(x, y, z) == null || this.carries(x, y, z)) {
                return false;
            }
        }
        return true;
    }

    /** @return whether something fell */
    private boolean analyse(final Run start) {
        final Set<Run> hanging = new LinkedHashSet<>();
        final Set<Run> pillars = new LinkedHashSet<>();
        final ArrayDeque<Run> open = new ArrayDeque<>();
        open.add(start);
        hanging.add(start);
        int blocks = 0;
        while (!open.isEmpty()) {
            final Run run = open.poll();
            blocks += run.hi - run.lo + 1;
            for (final Joint joint : this.joints(run)) {
                if (run.firm && (joint.to.firm || !this.isSlender(run, joint.lo - 1))) {
                    continue;
                }
                if ((joint.to.firm ? pillars : hanging).add(joint.to)) {
                    open.add(joint.to);
                }
            }
            if (hanging.size() > MAX_RUNS || blocks > MAX_SIZE) {
                this.done.addAll(hanging);
                return false;
            }
        }
        this.done.addAll(hanging);

        final Set<Joint> broken = new HashSet<>();
        final Set<BlockPos> spent = new HashSet<>();
        final List<Fracture> fractures = new ArrayList<>();
        for (int round = 0; round < MAX_ROUNDS; round++) {
            final List<Break> breaks = this.weakest(hanging, pillars, broken, spent);
            if (breaks.isEmpty()) {
                return false;
            }
            for (final Break b : breaks) {
                if (b.joint != null) {
                    final Joint cut = b.joint;
                    broken.add(cut);
                    fractures.add((x, y, z, dx, dy, dz) -> y >= cut.lo - 1 && y <= cut.lo + cut.height
                            && (x == cut.from.x && z == cut.from.z && x + dx == cut.to.x && z + dz == cut.to.z
                            || x == cut.to.x && z == cut.to.z && x + dx == cut.from.x && z + dz == cut.from.z));
                } else {
                    final BlockPos cut = b.section;
                    spent.add(cut);
                    fractures.add((x, y, z, dx, dy, dz) -> dy == 1 && x == cut.getX() && y == cut.getY() && z == cut.getZ()
                            || dy == -1 && x + dx == cut.getX() && y - 1 == cut.getY() && z + dz == cut.getZ());
                }
            }
            if (this.letGo(breaks, fractures)) {
                this.reset();
                return true; // the world has changed; the neighbours are looked at again in the next tick
            }
        }
        return false;
    }

    private boolean letGo(final List<Break> breaks, final List<Fracture> fractures) {
        boolean any = false;
        final Set<BlockPos> gone = new HashSet<>();
        for (final Break b : breaks) {
            final BlockPos start = b.joint != null ? new BlockPos(b.joint.from.x, b.joint.lo, b.joint.from.z) : b.section.up();
            if (gone.contains(start)) {
                continue;
            }
            final List<BlockPos> blocks = new SupportFinder(this.level, Config.maxBlocks, null, fractures).findFloating(start);
            if (blocks == null) {
                continue;
            }
            gone.addAll(blocks);
            // Torn off on one side it swings down around that side, otherwise it simply drops.
            Vector3d lean = b.lean;
            for (final Break other : breaks) {
                if (other.joint != null && lean != null && gone.contains(new BlockPos(other.joint.from.x, other.joint.lo, other.joint.from.z)) && other.lean.dot(lean) < 0.9) {
                    lean = null;
                }
            }
            this.collapse.accept(blocks, start, b.joint != null ? new BlockPos(b.joint.to.x, b.joint.lo, b.joint.to.z) : b.section, lean);
            any = true;
        }
        return any;
    }

    /** @return the contacts that are overloaded most, or nothing if everything holds */
    private List<Break> weakest(final Set<Run> hanging, final Set<Run> pillars, final Set<Joint> broken, final Set<BlockPos> spent) {
        // The way each run hands its weight to the ground.
        final PriorityQueue<Object[]> open = new PriorityQueue<>(Comparator.comparingDouble((Object[] e) -> (double) e[0]));
        for (final Run run : hanging) {
            run.cost = Double.MAX_VALUE;
            if (run.weight < 0) {
                run.weight = 0;
                for (int y = run.lo; y <= run.hi; y++) {
                    final BlockPos pos = new BlockPos(run.x, y, run.z);
                    final IBlockState state = this.world.state(run.x, y, run.z);
                    run.weight += state.getBlock() instanceof SlantedBlock ? Masses.at(this.level, pos)
                            : this.masses.computeIfAbsent(state, s -> Masses.at(this.level, pos));
                }
            }
            run.load = run.weight;
            run.loadX = run.weight * run.x;
            run.loadZ = run.weight * run.z;
        }
        for (final Run run : hanging) {
            for (final Joint joint : this.joints(run)) {
                if (joint.to.firm && !broken.contains(joint) && joint.length() < run.cost) {
                    run.cost = joint.length();
                    open.add(new Object[]{run.cost, run});
                }
            }
        }
        while (!open.isEmpty()) {
            final Object[] entry = open.poll();
            final Run run = (Run) entry[1];
            if ((double) entry[0] > run.cost) {
                continue;
            }
            for (final Joint joint : this.joints(run)) {
                final double cost = run.cost + joint.length();
                if (!joint.to.firm && cost < joint.to.cost - 1.0E-9 && !this.isBroken(broken, joint)) {
                    joint.to.cost = cost;
                    open.add(new Object[]{cost, joint.to});
                }
            }
        }

        final List<Break> breaks = new ArrayList<>();
        final List<Arrival> arrivals = new ArrayList<>();
        final List<Run> order = new ArrayList<>(hanging);
        order.sort(Comparator.comparingDouble((Run run) -> run.cost).reversed());
        final List<Joint> ways = new ArrayList<>();
        for (final Run run : order) {
            if (run.cost == Double.MAX_VALUE || run.load <= 0) {
                continue; // held in some other way, for example a branch joined at a corner
            }
            ways.clear();
            for (final Joint joint : this.joints(run)) {
                if (Math.abs((joint.to.firm ? 0 : joint.to.cost) + joint.length() - run.cost) < 1.0E-6 && !this.isBroken(broken, joint)) {
                    ways.add(joint);
                }
            }
            final double x = run.loadX / run.load;
            final double z = run.loadZ / run.load;
            for (final Joint joint : ways) {
                final double share = run.load / ways.size();
                final int sideX = run.x - joint.to.x;
                final int sideZ = run.z - joint.to.z;
                final double out = (x - joint.to.x) * sideX + (z - joint.to.z) * sideZ - 0.5;
                final double across = Math.abs((x - joint.to.x) * sideZ) + Math.abs((z - joint.to.z) * sideX);
                final double ratio = share * Math.hypot(out, across / 2) / joint.capacity;
                if (ratio > 1) {
                    breaks.add(new Break(ratio, joint, null, new Vector3d(sideX, 0, sideZ)));
                }
                if (joint.to.firm) {
                    arrivals.add(new Arrival(joint.to, joint.lo, share, x, z));
                } else {
                    joint.to.load += share;
                    joint.to.loadX += share * x;
                    joint.to.loadZ += share * z;
                }
            }
        }

        for (final Arrival lowest : arrivals) {
            final Run pillar = lowest.pillar;
            final BlockPos section = new BlockPos(pillar.x, lowest.lo - 1, pillar.z);
            if (!pillars.contains(pillar) || spent.contains(section) || !this.isSlender(pillar, section.getY())) {
                continue;
            }
            final Vector3d moment = new Vector3d();
            for (final Arrival other : arrivals) {
                if (other.pillar == pillar && other.lo >= lowest.lo) {
                    moment.add(other.load * (other.x - pillar.x), 0, other.load * (other.z - pillar.z));
                }
            }
            final double ratio = moment.length() / (strength(this.level, section, this.level.getBlockState(section)) * Config.strength);
            if (ratio > 1) {
                breaks.add(new Break(ratio, null, section, moment.normalize()));
            }
        }
        final double worst = breaks.stream().mapToDouble(b -> b.ratio).max().orElse(0);
        breaks.removeIf(b -> b.ratio < worst * 0.999);
        return breaks;
    }

    private boolean isBroken(final Set<Joint> broken, final Joint joint) {
        if (broken.isEmpty()) {
            return false;
        }
        return broken.contains(joint) || broken.stream().anyMatch(b -> b.from == joint.to && b.to == joint.from && b.lo == joint.lo);
    }
}
