package dev.worldphysics;

import com.mojang.authlib.GameProfile;
import dev.worldphysics.joml.Quaterniond;
import dev.worldphysics.joml.Vector3d;
import net.minecraft.block.Block;
import net.minecraft.block.properties.IProperty;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.network.EnumPacketDirection;
import net.minecraft.network.NetHandlerPlayServer;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.Packet;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameType;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeHooks;
import net.minecraftforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/** One test with its own place of 13 by 13 blocks in the air. */
final class H {
    final WorldServer world;
    final String name;
    final BlockPos zero;
    private final Map<Integer, List<Runnable>> plan = new TreeMap<>();
    private int now;
    String result;

    H(final WorldServer world, final String name, final BlockPos zero) {
        this.world = world;
        this.name = name;
        this.zero = zero;
    }

    void at(final int tick, final Runnable what) {
        this.plan.computeIfAbsent(tick, t -> new ArrayList<>()).add(what);
    }

    /** @return whether it is over */
    boolean tick() {
        this.run(this.now);
        this.plan.remove(this.now++);
        if (this.result == null && this.plan.isEmpty()) {
            this.result = "";
        }
        return this.result != null;
    }

    private void run(final int tick) {
        try {
            for (final Runnable one : new ArrayList<>(this.plan.getOrDefault(tick, new ArrayList<>()))) {
                one.run();
            }
        } catch (final Throwable e) {
            this.result = "tick " + tick + ": " + e + " at " + Arrays.stream(e.getStackTrace()).filter(s -> s.getClassName().startsWith("dev.worldphysics") && !s.getClassName().equals("dev.worldphysics.H") && !s.getClassName().contains("$$") && !s.getClassName().endsWith(".Tests")).limit(3).map(s -> s.getFileName() + ":" + s.getLineNumber()).reduce("", (a, b) -> a + " | " + b);
            if (!(e instanceof AssertionError)) {
                e.printStackTrace();
            }
        }
    }

    void say(final String text) {
        System.out.println("TRIAL " + this.name + ": " + text);
    }

    static void check(final boolean ok, final String otherwise) {
        if (!ok) {
            throw new AssertionError(otherwise);
        }
    }

    static void same(final String what, final Object is, final Object wanted) {
        check(is.equals(wanted), what + " is " + is + " instead of " + wanted);
    }

    BlockPos pos(final int x, final int y, final int z) {
        return this.zero.add(x, y, z);
    }

    Vec3d vec(final double x, final double y, final double z) {
        return new Vec3d(this.zero).add(x, y, z);
    }

    void set(final int x, final int y, final int z, final Block block) {
        this.set(x, y, z, block.getDefaultState());
    }

    void set(final int x, final int y, final int z, final IBlockState state) {
        this.world.setBlockState(this.pos(x, y, z), state, 3);
    }

    IBlockState get(final int x, final int y, final int z) {
        return this.world.getBlockState(this.pos(x, y, z));
    }

    void is(final Block block, final int x, final int y, final int z) {
        check(this.get(x, y, z).getBlock() == block, x + " " + y + " " + z + " is " + this.get(x, y, z) + " instead of " + block);
    }

    void fill(final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final Block block) {
        this.fill(x1, y1, z1, x2, y2, z2, block.getDefaultState());
    }

    void fill(final int x1, final int y1, final int z1, final int x2, final int y2, final int z2, final IBlockState state) {
        for (int y = y1; y <= y2; y++) {
            for (int x = x1; x <= x2; x++) {
                for (int z = z1; z <= z2; z++) {
                    this.set(x, y, z, state);
                }
            }
        }
    }

    void floor() {
        this.fill(0, 0, 0, 12, 0, 12, Blocks.BEDROCK);
    }

    /** What rolls away stays here. */
    void walls() {
        this.fill(-1, 0, -1, 13, 9, 13, Blocks.BARRIER);
        this.fill(0, 1, 0, 12, 9, 12, Blocks.AIR);
        this.floor();
    }

    void planks(final int y) {
        this.fill(3, y, 5, 9, y, 7, Blocks.PLANKS);
    }

    AxisAlignedBB bounds() {
        return new AxisAlignedBB(this.vec(-5, -2, -5), this.vec(18, 32, 18));
    }

    List<FallingStructure> structures() {
        final List<FallingStructure> found = new ArrayList<>();
        for (final FallingStructure s : Structures.in(this.world)) {
            if (!s.isDead && this.bounds().contains(s.position())) {
                found.add(s);
            }
        }
        found.sort(Comparator.comparingInt(s -> -s.states.length));
        return found;
    }

    FallingStructure first() {
        check(!this.structures().isEmpty(), "there is no structure");
        return this.structures().get(0);
    }

    void expect(final int count) {
        same("number of structures", this.structures().size(), count);
    }

    int count(final Block block) {
        return this.structures().stream().mapToInt(s -> count(s, block)).sum();
    }

    static int count(final FallingStructure s, final Block block) {
        return (int) Arrays.stream(s.states).filter(b -> b.getBlock() == block).count();
    }

    int items(final Item item) {
        return this.stacks().stream().filter(s -> s.getItem() == item).mapToInt(ItemStack::getCount).sum();
    }

    int quarters(final ItemStack whole) {
        return this.stacks().stream().filter(s -> s.getItem() == Quarters.PIECE && Quarters.same(Quarters.whole(s), whole)).mapToInt(ItemStack::getCount).sum();
    }

    private List<ItemStack> stacks() {
        final List<ItemStack> all = new ArrayList<>();
        this.world.getEntitiesWithinAABB(EntityItem.class, this.bounds()).stream().filter(e -> !e.isDead).forEach(e -> all.add(e.getItem())); // two that lie together become one, the other is still listed for a moment
        return all;
    }

    FallingStructure loose(final int x1, final int y1, final int z1, final int x2, final int y2, final int z2) {
        final List<BlockPos> blocks = new ArrayList<>();
        for (int y = y1; y <= y2; y++) {
            for (int x = x1; x <= x2; x++) {
                for (int z = z1; z <= z2; z++) {
                    if (this.get(x, y, z).getBlock() != Blocks.AIR) {
                        blocks.add(this.pos(x, y, z));
                    }
                }
            }
        }
        return Structures.start(this.world, blocks);
    }

    FallingStructure loose() {
        return this.loose(0, 1, 0, 12, 10, 12);
    }

    static void turn(final FallingStructure s, final double angle, final double up) {
        s.body.place(new Vector3d(s.body.position).add(0, up, 0), new Quaterniond().rotationZ(Math.toRadians(angle)), new Vector3d(), new Vector3d());
        s.body.sleep();
        s.follow();
    }

    static Vector3d top(final FallingStructure s) {
        return s.body.rotation.transform(new Vector3d(0, 1, 0));
    }

    double height(final FallingStructure s) {
        return s.posY - this.zero.getY() - 1;
    }

    FakePlayer player(final GameType mode, final ItemStack held) {
        final FakePlayer player = new FakePlayer(this.world, new GameProfile(UUID.randomUUID(), "worker"));
        new NetHandlerPlayServer(this.world.getMinecraftServer(), new NetworkManager(EnumPacketDirection.SERVERBOUND), player) {
            @Override
            public void sendPacket(final Packet<?> packet) {
            }
        };
        player.interactionManager.setGameType(mode);
        player.setHeldItem(EnumHand.MAIN_HAND, held);
        final Vec3d at = this.vec(6.5, 1, 1.5);
        player.setPosition(at.x, at.y, at.z);
        return player;
    }

    FakePlayer player(final Item held) {
        return this.player(GameType.SURVIVAL, held == null ? ItemStack.EMPTY : new ItemStack(held));
    }

    FakePlayer near(final FallingStructure s, final int x, final int y, final int z, final EnumFacing side) {
        final FakePlayer player = this.player((Item) null);
        final Vec3d at = s.toWorld(new Vec3d(this.pos(x, y, z)).add(0.5, 0.5, 0.5).add(new Vec3d(side.getDirectionVec()).scale(2.5)));
        player.setPosition(at.x, at.y - player.getEyeHeight(), at.z);
        return player;
    }

    static FakePlayer holding(final FakePlayer player, final ItemStack stack) {
        player.setHeldItem(EnumHand.MAIN_HAND, stack);
        return player;
    }

    IBlockState state(final FallingStructure s, final int x, final int y, final int z) {
        final int cell = s.cell(this.pos(x, y, z));
        return cell < 0 ? Blocks.AIR.getDefaultState() : s.states[cell];
    }

    <T extends Comparable<T>> void has(final FallingStructure s, final int x, final int y, final int z, final IProperty<T> property, final T wanted) {
        final IBlockState state = this.state(s, x, y, z);
        check(state.getPropertyKeys().contains(property) && state.getValue(property).equals(wanted), x + " " + y + " " + z + " is " + state + ", " + property.getName() + " should be " + wanted);
    }

    void has(final FallingStructure s, final int x, final int y, final int z, final Block wanted) {
        check(this.state(s, x, y, z).getBlock() == wanted, x + " " + y + " " + z + " is " + this.state(s, x, y, z) + " instead of " + wanted);
    }

    /** What the client sends for a right click. */
    void click(final FakePlayer player, final FallingStructure s, final int x, final int y, final int z, final EnumFacing side) {
        final BlockPos pos = this.pos(x, y, z);
        final Vec3d middle = new Vec3d(pos).add(0.5, 0.5, 0.5), look = s.toWorld(middle).subtract(player.getPositionEyes(1));
        player.rotationYaw = (float) Math.toDegrees(Math.atan2(-look.x, look.z));
        player.rotationPitch = (float) -Math.toDegrees(Math.atan2(look.y, Math.sqrt(look.x * look.x + look.z * look.z)));
        Opening.receive(player, s, pos, side, middle.add(new Vec3d(side.getDirectionVec()).scale(0.5)), false);
    }

    /** The same calls the server makes for a real hit. */
    void hit(final FakePlayer player, final int x, final int y, final int z, final EnumFacing face) {
        final BlockPos pos = this.pos(x, y, z);
        ForgeHooks.onLeftClickBlock(player, pos, face, new Vec3d(pos).add(0.5, 0.5, 0.5).add(new Vec3d(face.getDirectionVec()).scale(0.5)));
        player.interactionManager.tryHarvestBlock(pos);
    }

    void use(final FakePlayer player, final int x, final int y, final int z, final EnumFacing face) {
        player.interactionManager.processRightClickBlock(player, this.world, player.getHeldItemMainhand(), EnumHand.MAIN_HAND, this.pos(x, y, z), face,
                0.5F + 0.5F * face.getXOffset(), 0.5F + 0.5F * face.getYOffset(), 0.5F + 0.5F * face.getZOffset());
    }

    EntityVillager victim(final double x, final double y, final double z) {
        final EntityVillager villager = new EntityVillager(this.world);
        final Vec3d at = this.vec(x, y, z);
        villager.setPosition(at.x, at.y, at.z);
        villager.setNoAI(true);
        this.world.spawnEntity(villager);
        return villager;
    }

    <T extends Entity> List<T> entities(final Class<T> type) {
        return this.world.getEntitiesWithinAABB(type, this.bounds());
    }

    static float health(final EntityLivingBase who) {
        return who.getHealth();
    }
}
