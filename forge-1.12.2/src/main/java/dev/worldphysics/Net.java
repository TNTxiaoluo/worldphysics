package dev.worldphysics;

import dev.worldphysics.joml.Quaternionf;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.PacketBuffer;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** What server and clients tell each other. */
public final class Net {
    static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel(WorldPhysics.MOD_ID);
    /** The world the client shows, filled in on the client. */
    static Supplier<World> clientWorld = () -> null;

    private Net() {
    }

    static void init() {
        final Handler handler = new Handler();
        CHANNEL.registerMessage(handler, Bump.class, 0, Side.SERVER);
        CHANNEL.registerMessage(handler, Hit.class, 1, Side.SERVER);
        CHANNEL.registerMessage(handler, Use.class, 2, Side.SERVER);
        CHANNEL.registerMessage(handler, Blocks.class, 3, Side.CLIENT);
        CHANNEL.registerMessage(handler, Changed.class, 4, Side.CLIENT);
        CHANNEL.registerMessage(handler, Pose.class, 5, Side.CLIENT);
        CHANNEL.registerMessage(handler, Slide.class, 6, Side.CLIENT);
        CHANNEL.registerMessage(handler, Moved.class, 7, Side.CLIENT);
    }

    static void send(final FallingStructure structure, final IMessage message) {
        CHANNEL.sendToAllTracking(message, structure);
    }

    /** Everything happens on the thread of the game. */
    private static final class Handler implements IMessageHandler<Message, IMessage> {
        @Override
        public IMessage onMessage(final Message message, final MessageContext context) {
            final EntityPlayerMP player = context.side == Side.SERVER ? context.getServerHandler().player : null;
            FMLCommonHandler.instance().getWorldThread(context.netHandler).addScheduledTask(() -> message.run(player));
            return null;
        }
    }

    private static FallingStructure find(final World world, final int id) {
        final Entity entity = world == null ? null : world.getEntityByID(id);
        return entity instanceof FallingStructure ? (FallingStructure) entity : null;
    }

    abstract static class Message implements IMessage {
        /** @param player who sent it, or null if it came from the server */
        abstract void run(EntityPlayerMP player);

        abstract void read(PacketBuffer in) throws IOException;

        abstract void write(PacketBuffer out);

        @Override
        public final void fromBytes(final ByteBuf buf) {
            try {
                this.read(new PacketBuffer(buf));
            } catch (final IOException e) {
                throw new IllegalStateException(e);
            }
        }

        @Override
        public final void toBytes(final ByteBuf buf) {
            this.write(new PacketBuffer(buf));
        }
    }

    public static final class Bump extends Message {
        private BlockPos notch;
        private float angle;

        public Bump() {
        }

        Bump(final BlockPos notch, final float angle) {
            this.notch = notch;
            this.angle = angle;
        }

        @Override
        void read(final PacketBuffer in) {
            this.notch = in.readBlockPos();
            this.angle = in.readFloat();
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeBlockPos(this.notch);
            out.writeFloat(this.angle);
        }

        @Override
        void run(final EntityPlayerMP player) {
            Bumping.receive(player, this.notch, this.angle);
        }
    }

    /** Someone works on a block. Its place is in the coordinates of the structure. */
    public static final class Hit extends Message {
        private int structure;
        private BlockPos block;
        private EnumFacing face;
        private boolean done;

        public Hit() {
        }

        Hit(final int structure, final BlockPos block, final EnumFacing face, final boolean done) {
            this.structure = structure;
            this.block = block;
            this.face = face;
            this.done = done;
        }

        @Override
        void read(final PacketBuffer in) {
            this.structure = in.readVarInt();
            this.block = in.readBlockPos();
            this.face = EnumFacing.byIndex(in.readByte());
            this.done = in.readBoolean();
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeVarInt(this.structure);
            out.writeBlockPos(this.block);
            out.writeByte(this.face.getIndex());
            out.writeBoolean(this.done);
        }

        @Override
        void run(final EntityPlayerMP player) {
            final FallingStructure target = find(player.world, this.structure);
            if (target != null) {
                Hitting.receive(player, target, this.block, this.face, this.done);
            }
        }
    }

    /** A right click. Block, side and point are in the coordinates of the structure. */
    public static final class Use extends Message {
        private int structure;
        private BlockPos block;
        private EnumFacing face;
        private Vec3d point;
        private boolean offhand;

        public Use() {
        }

        Use(final int structure, final BlockPos block, final EnumFacing face, final Vec3d point, final boolean offhand) {
            this.structure = structure;
            this.block = block;
            this.face = face;
            this.point = point;
            this.offhand = offhand;
        }

        @Override
        void read(final PacketBuffer in) {
            this.structure = in.readVarInt();
            this.block = in.readBlockPos();
            this.face = EnumFacing.byIndex(in.readByte());
            this.point = new Vec3d(in.readDouble(), in.readDouble(), in.readDouble());
            this.offhand = in.readBoolean();
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeVarInt(this.structure);
            out.writeBlockPos(this.block);
            out.writeByte(this.face.getIndex());
            out.writeDouble(this.point.x).writeDouble(this.point.y).writeDouble(this.point.z);
            out.writeBoolean(this.offhand);
        }

        @Override
        void run(final EntityPlayerMP player) {
            final FallingStructure target = find(player.world, this.structure);
            if (target != null) {
                Opening.receive(player, target, this.block, this.face, this.point, this.offhand);
            }
        }
    }

    /** All blocks of a structure after some of them changed. */
    public static final class Blocks extends Message {
        private int structure;
        private byte[] data;

        public Blocks() {
        }

        Blocks(final FallingStructure structure) {
            this.structure = structure.getEntityId();
            final ByteBuf out = Unpooled.buffer();
            structure.writeBlocks(out);
            this.data = new byte[out.readableBytes()];
            out.readBytes(this.data);
        }

        @Override
        void read(final PacketBuffer in) {
            this.structure = in.readVarInt();
            this.data = in.readByteArray();
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeVarInt(this.structure);
            out.writeByteArray(this.data);
        }

        @Override
        void run(final EntityPlayerMP player) {
            final FallingStructure target = find(clientWorld.get(), this.structure);
            if (target != null) {
                target.readBlocks(Unpooled.wrappedBuffer(this.data));
            }
        }
    }

    /** Blocks that only look different, like a lamp that goes on or a pot with a new flower. */
    public static final class Changed extends Message {
        private int structure;
        private final Map<BlockPos, IBlockState> blocks = new HashMap<>();
        private final Map<BlockPos, NBTTagCompound> looks = new HashMap<>();

        public Changed() {
        }

        Changed(final FallingStructure structure, final Map<BlockPos, IBlockState> blocks, final Map<BlockPos, NBTTagCompound> looks) {
            this.structure = structure.getEntityId();
            this.blocks.putAll(blocks);
            this.looks.putAll(looks);
        }

        @Override
        void read(final PacketBuffer in) throws IOException {
            this.structure = in.readVarInt();
            for (int i = in.readVarInt(); i > 0; i--) {
                this.blocks.put(in.readBlockPos(), Block.getStateById(in.readVarInt()));
            }
            for (int i = in.readVarInt(); i > 0; i--) {
                this.looks.put(in.readBlockPos(), in.readCompoundTag());
            }
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeVarInt(this.structure);
            out.writeVarInt(this.blocks.size());
            this.blocks.forEach((pos, state) -> out.writeBlockPos(pos).writeVarInt(Block.getStateId(state)));
            out.writeVarInt(this.looks.size());
            this.looks.forEach((pos, tag) -> out.writeBlockPos(pos).writeCompoundTag(tag));
        }

        @Override
        void run(final EntityPlayerMP player) {
            final FallingStructure target = find(clientWorld.get(), this.structure);
            if (target != null) {
                target.show(this.blocks, this.looks);
            }
        }
    }

    /** A piston moved these blocks of a structure by one. They are there already, but it shall look as if they slide. */
    public static final class Slide extends Message {
        /** Ticks it takes, as in the world. */
        static final int TICKS = 2;
        private int structure;
        /** The piston, and how it looks in the meantime if that is not how it is. */
        BlockPos piston;
        IBlockState meanwhile;
        EnumFacing to;
        /** Where they are now. */
        final Map<BlockPos, IBlockState> blocks = new HashMap<>();
        /** Client: age of the structure when it began. */
        int start;

        public Slide() {
        }

        Slide(final FallingStructure structure, final BlockPos piston, final IBlockState meanwhile, final EnumFacing to) {
            this.structure = structure.getEntityId();
            this.piston = piston;
            this.meanwhile = meanwhile;
            this.to = to;
        }

        @Override
        void read(final PacketBuffer in) {
            this.structure = in.readVarInt();
            this.piston = in.readBlockPos();
            this.meanwhile = in.readBoolean() ? Block.getStateById(in.readVarInt()) : null;
            this.to = EnumFacing.byIndex(in.readByte());
            for (int i = in.readVarInt(); i > 0; i--) {
                this.blocks.put(in.readBlockPos(), Block.getStateById(in.readVarInt()));
            }
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeVarInt(this.structure);
            out.writeBlockPos(this.piston);
            out.writeBoolean(this.meanwhile != null);
            if (this.meanwhile != null) {
                out.writeVarInt(Block.getStateId(this.meanwhile));
            }
            out.writeByte(this.to.getIndex());
            out.writeVarInt(this.blocks.size());
            this.blocks.forEach((pos, state) -> out.writeBlockPos(pos).writeVarInt(Block.getStateId(state)));
        }

        @Override
        void run(final EntityPlayerMP player) {
            final FallingStructure target = find(clientWorld.get(), this.structure);
            if (target != null && !this.blocks.isEmpty()) {
                this.start = target.ticksExisted;
                target.slides.forEach(old -> {
                    old.blocks.keySet().removeAll(this.blocks.keySet());
                    if (old.piston.equals(this.piston)) {
                        old.meanwhile = null;
                    }
                });
                target.slides.add(this);
                target.version++;
            }
        }
    }

    /** A piston of a structure pushes a block of the world. */
    public static final class Moved extends Message {
        private BlockPos from;
        private IBlockState state;
        private EnumFacing to;

        public Moved() {
        }

        Moved(final BlockPos from, final IBlockState state, final EnumFacing to) {
            this.from = from;
            this.state = state;
            this.to = to;
        }

        @Override
        void read(final PacketBuffer in) {
            this.from = in.readBlockPos();
            this.state = Block.getStateById(in.readVarInt());
            this.to = EnumFacing.byIndex(in.readByte());
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeBlockPos(this.from).writeVarInt(Block.getStateId(this.state));
            out.writeByte(this.to.getIndex());
        }

        @Override
        void run(final EntityPlayerMP player) {
            final World world = clientWorld.get();
            if (world != null && world.isBlockLoaded(this.from) && world.isBlockLoaded(this.from.offset(this.to))) {
                world.setBlockToAir(this.from);
                Pushing.slide(world, this.from.offset(this.to), this.state, this.to);
            }
        }
    }

    /** Where a structure is now. */
    public static final class Pose extends Message {
        private int structure;
        private double x, y, z;
        private final Quaternionf turn = new Quaternionf();

        public Pose() {
        }

        Pose(final FallingStructure structure) {
            this.structure = structure.getEntityId();
            this.x = structure.posX;
            this.y = structure.posY;
            this.z = structure.posZ;
            this.turn.set(structure.now);
        }

        @Override
        void read(final PacketBuffer in) {
            this.structure = in.readVarInt();
            this.x = in.readDouble();
            this.y = in.readDouble();
            this.z = in.readDouble();
            this.turn.set(in.readFloat(), in.readFloat(), in.readFloat(), in.readFloat());
        }

        @Override
        void write(final PacketBuffer out) {
            out.writeVarInt(this.structure);
            out.writeDouble(this.x).writeDouble(this.y).writeDouble(this.z);
            out.writeFloat(this.turn.x).writeFloat(this.turn.y).writeFloat(this.turn.z).writeFloat(this.turn.w);
        }

        @Override
        void run(final EntityPlayerMP player) {
            final FallingStructure target = find(clientWorld.get(), this.structure);
            if (target != null) {
                target.pose(this.x, this.y, this.z, this.turn);
            }
        }
    }
}
