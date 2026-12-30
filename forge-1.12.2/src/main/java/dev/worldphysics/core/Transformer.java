package dev.worldphysics.core;

import net.minecraft.launchwrapper.IClassTransformer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Adds calls to Hooks to a few methods of the game. There are no other changes, and none of them needs new stack frames
 * besides the trivial one after a jump at the very beginning. The names are those the game has while it runs.
 */
public final class Transformer implements IClassTransformer, Opcodes {
    /** What could not be put in place, for example because another mod changed the same method. */
    public static final List<String> MISSING = Collections.synchronizedList(new ArrayList<>());
    public static final List<String> DONE = Collections.synchronizedList(new ArrayList<>());

    private static final Logger LOGGER = LogManager.getLogger("worldphysics");
    private static final String HOOKS = "dev/worldphysics/Hooks", CLIENT = "dev/worldphysics/HooksClient";
    private static final String WORLD = "Lnet/minecraft/world/World;", POS = "Lnet/minecraft/util/math/BlockPos;", STATE = "Lnet/minecraft/block/state/IBlockState;",
            BLOCK = "Lnet/minecraft/block/Block;", TILE = "Lnet/minecraft/tileentity/TileEntity;", SIDE = "Lnet/minecraft/util/EnumFacing;", BOX = "Lnet/minecraft/util/math/AxisAlignedBB;",
            ENTITY = "Lnet/minecraft/entity/Entity;", PLAYER = "Lnet/minecraft/entity/player/EntityPlayer;", RAY = "Lnet/minecraft/util/math/RayTraceResult;", VEC = "Lnet/minecraft/util/math/Vec3d;",
            LIST = "Ljava/util/List;", TEST = "Lcom/google/common/base/Predicate;", RANDOM = "Ljava/util/Random;", STACK = "Lnet/minecraft/item/ItemStack;",
            SOUND = "Lnet/minecraft/util/SoundEvent;Lnet/minecraft/util/SoundCategory;FF", ON_UPDATE = "func_70071_h_";

    private ClassNode node;

    @Override
    public byte[] transform(final String name, final String real, final byte[] code) {
        if (code == null) {
            return null;
        }
        switch (real) {
            case "net.minecraft.world.World":
            case "net.minecraft.world.WorldServer":
            case "net.minecraft.world.chunk.Chunk":
            case "net.minecraft.entity.Entity":
            case "net.minecraft.entity.projectile.EntityArrow":
            case "net.minecraft.entity.projectile.EntityThrowable":
            case "net.minecraft.entity.projectile.EntityFireball":
            case "net.minecraft.entity.projectile.EntityFishHook":
            case "net.minecraft.entity.projectile.ProjectileHelper":
            case "net.minecraft.network.NetHandlerPlayServer":
            case "net.minecraft.entity.player.EntityPlayerMP":
            case "net.minecraft.server.management.PlayerInteractionManager":
            case "net.minecraft.client.util.RecipeItemHelper":
            case "net.minecraft.tileentity.TileEntityHopper":
            case "net.minecraft.client.multiplayer.PlayerControllerMP":
            case "net.minecraft.client.multiplayer.WorldClient":
            case "net.minecraft.client.Minecraft":
                break;
            default:
                return code;
        }
        try {
            this.node = new ClassNode();
            new ClassReader(code).accept(this.node, 0);
            this.change(real.substring(real.lastIndexOf('.') + 1));
            final ClassWriter out = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            this.node.accept(out);
            return out.toByteArray();
        } catch (final RuntimeException e) {
            LOGGER.error("{} stays as it is", real, e);
            MISSING.add(real);
            return code;
        }
    }

    private void change(final String name) {
        switch (name) {
            case "World":
                this.instead("func_180495_p", "(" + POS + ")" + STATE, "getBlockState");
                this.instead("func_175625_s", "(" + POS + ")" + TILE, "getTileEntity");
                this.instead("func_180501_a", "(" + POS + STATE + "I)Z", "setBlockState");
                this.instead("func_175690_a", "(" + POS + TILE + ")V", "setTileEntity");
                this.instead("func_175713_t", "(" + POS + ")V", "removeTileEntity");
                this.instead("func_175727_C", "(" + POS + ")Z", "isRainingAt");
                this.instead("func_184138_a", "(" + POS + STATE + STATE + "I)V", "notifyBlockUpdate");
                this.instead("func_175646_b", "(" + POS + TILE + ")V", "markChunkDirty");
                this.instead("func_175667_e", "(" + POS + ")Z", "isBlockLoaded");
                this.instead("func_175668_a", "(" + POS + "Z)Z", "isBlockLoaded");
                this.instead("func_175663_a", "(IIIIIIZ)Z", "isAreaLoaded");
                this.instead("func_184148_a", "(" + PLAYER + "DDD" + SOUND + ")V", "playSound");
                this.instead("func_180498_a", "(" + PLAYER + "I" + POS + "I)V", "playEvent");
                this.instead("func_72838_d", "(" + ENTITY + ")Z", "spawnEntity");
                this.instead("func_175674_a", "(" + ENTITY + BOX + TEST + ")" + LIST, "getEntities");
                this.instead("func_175647_a", "(Ljava/lang/Class;" + BOX + TEST + ")" + LIST, "getEntities");
                this.instead("func_72917_a", "(" + BOX + ENTITY + ")Z", "checkNoEntityCollision");
                this.instead("func_175699_k", "(" + POS + ")I", "getLight");
                this.instead("func_175721_c", "(" + POS + "Z)I", "getLight");
                this.instead("func_175671_l", "(" + POS + ")I", "getLight");
                this.instead("func_175678_i", "(" + POS + ")Z", "canSeeSky");
                this.instead("isSideSolid", "(" + POS + SIDE + "Z)Z", "isSideSolid");
                this.instead("func_175677_d", "(" + POS + "Z)Z", "isBlockNormalCube");
                this.instead("func_180494_b", "(" + POS + ")Lnet/minecraft/world/biome/Biome;", "getBiome");
                this.instead("func_175720_a", "(IZDDDDDD[I)V", "spawnParticle");
                this.result("func_175651_c", "(" + POS + SIDE + ")I", "getRedstonePower", WORLD);
                this.result("func_175627_a", "(" + POS + SIDE + ")I", "getStrongPower", WORLD);
                break;
            case "WorldServer":
                this.instead("func_175654_a", "(" + POS + BLOCK + "II)V", "updateBlockTick");
                this.instead("func_184145_b", "(" + POS + BLOCK + ")Z", "isUpdateScheduled");
                this.instead("func_175691_a", "(" + POS + BLOCK + ")Z", "isUpdateScheduled");
                this.instead("func_175641_c", "(" + POS + BLOCK + "II)V", "addBlockEvent");
                this.redirect(null, "func_180650_b", "(" + WORLD + POS + STATE + RANDOM + ")V", "updateTick", BLOCK, 2);
                this.redirect(null, "func_180645_a", "(" + WORLD + POS + STATE + RANDOM + ")V", "randomTick", BLOCK, 1);
                break;
            case "WorldClient":
                this.instead("func_184134_a", "(DDD" + SOUND + "Z)V", "playSound");
                break;
            case "Chunk":
                this.redirect("func_177436_a", "func_180663_b", "(" + WORLD + POS + STATE + ")V", "breakBlock", BLOCK, 1);
                final MethodNode populate = this.method("func_186034_a", "(Lnet/minecraft/world/gen/IChunkGenerator;)V");
                populate.instructions.insert(this.call("beginNatural", "()V"));
                this.atReturn(populate, () -> list(this.call("endNatural", "()V")));
                break;
            case "Entity":
                this.move();
                break;
            case "EntityArrow":
                this.cancel(ON_UPDATE, "()V", HOOKS, "arrowTick", "Lnet/minecraft/entity/projectile/EntityArrow;");
                this.cancel("func_184549_a", "(" + RAY + ")V", HOOKS, "arrowHit", "Lnet/minecraft/entity/projectile/EntityArrow;");
                this.redirect(ON_UPDATE, "func_147447_a", "(" + VEC + VEC + "ZZZ)" + RAY, "rayTrace", WORLD, 1);
                break;
            case "EntityThrowable":
                this.redirect(ON_UPDATE, "func_72933_a", "(" + VEC + VEC + ")" + RAY, "rayTrace", WORLD, 1);
                this.impact("func_70184_a");
                break;
            case "EntityFireball":
                this.impact("func_70227_a");
                break;
            case "EntityFishHook":
                this.redirect(null, "func_147447_a", "(" + VEC + VEC + "ZZZ)" + RAY, "rayTrace", WORLD, 1);
                break;
            case "ProjectileHelper":
                this.redirect("func_188802_a", "func_147447_a", "(" + VEC + VEC + "ZZZ)" + RAY, "rayTrace", WORLD, 1);
                break;
            case "NetHandlerPlayServer":
                this.redirect(null, "func_72829_c", "(" + BOX + ")Z", "checkBlockCollision", WORLD, 1);
                break;
            case "EntityPlayerMP":
                this.cancel("func_175141_a", "(Lnet/minecraft/tileentity/TileEntitySign;)V", HOOKS, "noSign", PLAYER);
                break;
            case "PlayerInteractionManager":
                this.redirect("removeBlock", "removedByPlayer", "(" + STATE + WORLD + POS + PLAYER + "Z)Z", "removedByPlayer", BLOCK, 1);
                this.redirect("func_180237_b", "func_179548_a", "(" + WORLD + STATE + POS + PLAYER + ")V", "onBlockDestroyed", STACK, 1);
                break;
            case "PlayerControllerMP":
                this.redirect("func_187103_a", "removedByPlayer", "(" + STATE + WORLD + POS + PLAYER + "Z)Z", "removedByPlayer", BLOCK, 1);
                this.redirect("func_187103_a", "func_179548_a", "(" + WORLD + STATE + POS + PLAYER + ")V", "onBlockDestroyed", STACK, 1);
                this.atReturn(this.method("func_180512_c", "(" + POS + SIDE + ")Z"), () -> list(new VarInsnNode(ALOAD, 0), new VarInsnNode(ALOAD, 0),
                        new FieldInsnNode(GETFIELD, this.node.name, "field_78781_i", "I"), this.call("hitDelay", "(I)I"), new FieldInsnNode(PUTFIELD, this.node.name, "field_78781_i", "I")));
                break;
            case "TileEntityHopper":
                this.result("func_145893_b", "(" + WORLD + "DDD)Lnet/minecraft/inventory/IInventory;", "getInventoryAtPosition", null);
                break;
            case "RecipeItemHelper":
                this.result("func_194113_b", "(" + STACK + ")I", "pack", null);
                this.result("func_194115_b", "(I)" + STACK, "unpack", null);
                break;
            case "Minecraft":
                this.cancel("func_147116_af", "()V", CLIENT, "clickMouse", "Lnet/minecraft/client/Minecraft;");
                this.cancel("func_147121_ag", "()V", CLIENT, "rightClickMouse", "Lnet/minecraft/client/Minecraft;");
                this.cancel("func_147115_a", "(Z)V", CLIENT, "holdMouse", "Lnet/minecraft/client/Minecraft;");
                break;
            default:
                break;
        }
    }

    private MethodNode method(final String name, final String desc) {
        for (final MethodNode method : this.node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        throw new IllegalStateException("There is no " + this.node.name + "." + name + desc);
    }

    private void found(final String what, final int count, final int wanted) {
        if (count >= wanted) {
            DONE.add(this.node.name + "." + what);
        } else {
            MISSING.add(this.node.name + "." + what);
            LOGGER.error("Another mod has changed {}, so {} does not work", this.node.name, what);
        }
    }

    private MethodInsnNode call(final String hook, final String desc) {
        return new MethodInsnNode(INVOKESTATIC, HOOKS, hook, desc, false);
    }

    private static InsnList list(final AbstractInsnNode... all) {
        final InsnList list = new InsnList();
        for (final AbstractInsnNode one : all) {
            list.add(one);
        }
        return list;
    }

    private static void arguments(final InsnList list, final MethodNode method) {
        int at = 0;
        if ((method.access & ACC_STATIC) == 0) {
            list.add(new VarInsnNode(ALOAD, at++));
        }
        for (final Type type : Type.getArgumentTypes(method.desc)) {
            list.add(new VarInsnNode(type.getOpcode(ILOAD), at));
            at += type.getSize();
        }
    }

    /** While the world stands for a structure, the hook answers instead. */
    private void instead(final String name, final String desc, final String hook) {
        final MethodNode method = this.method(name, desc);
        final LabelNode on = new LabelNode();
        final InsnList code = list(new VarInsnNode(ALOAD, 0), this.call("within", "(" + WORLD + ")Z"), new JumpInsnNode(IFEQ, on));
        arguments(code, method);
        code.add(this.call(hook, "(" + WORLD + desc.substring(1)));
        code.add(new InsnNode(Type.getReturnType(desc).getOpcode(IRETURN)));
        code.add(on);
        code.add(new FrameNode(F_SAME, 0, null, 0, null));
        code.add(new InsnNode(NOP));
        method.instructions.insert(code);
        this.found(hook, 1, 1);
    }

    /** Nothing else happens if the hook says so. */
    private void cancel(final String name, final String desc, final String owner, final String hook, final String self) {
        final MethodNode method = this.method(name, desc);
        final LabelNode on = new LabelNode();
        final InsnList code = new InsnList();
        arguments(code, method);
        code.add(new MethodInsnNode(INVOKESTATIC, owner, hook, "(" + self + desc.substring(1, desc.indexOf(')')) + ")Z", false));
        code.add(new JumpInsnNode(IFEQ, on));
        code.add(new InsnNode(RETURN));
        code.add(on);
        code.add(new FrameNode(F_SAME, 0, null, 0, null));
        code.add(new InsnNode(NOP));
        method.instructions.insert(code);
        this.found(hook, 1, 1);
    }

    /** The hook gets the result and may return another one. */
    private void result(final String name, final String desc, final String hook, final String self) {
        final MethodNode method = this.method(name, desc);
        final String type = Type.getReturnType(desc).getDescriptor();
        this.atReturn(method, () -> {
            final InsnList code = new InsnList();
            arguments(code, method);
            code.add(this.call(hook, "(" + type + (self == null ? "" : self) + desc.substring(1)));
            return code;
        });
        this.found(hook, 1, 1);
    }

    private interface Code {
        InsnList make();
    }

    private void atReturn(final MethodNode method, final Code code) {
        for (final AbstractInsnNode one : method.instructions.toArray()) {
            if (one.getOpcode() >= IRETURN && one.getOpcode() <= RETURN) {
                method.instructions.insertBefore(one, code.make());
            }
        }
    }

    /** @param in the method to look at, or null for all */
    private void redirect(final String in, final String name, final String desc, final String hook, final String self, final int wanted) {
        int count = 0;
        for (final MethodNode method : this.node.methods) {
            if (in != null && !method.name.equals(in)) {
                continue;
            }
            for (final AbstractInsnNode one : method.instructions.toArray()) {
                if (one.getOpcode() == INVOKEVIRTUAL && ((MethodInsnNode) one).name.equals(name) && ((MethodInsnNode) one).desc.equals(desc)) {
                    method.instructions.set(one, this.call(hook, "(" + self + desc.substring(1)));
                    count++;
                }
            }
        }
        this.found(hook, count, wanted);
    }

    /** Something thrown hits something: tell the hook before the usual things happen. */
    private void impact(final String name) {
        int count = 0;
        for (final MethodNode method : this.node.methods) {
            if (!method.name.equals(ON_UPDATE)) {
                continue;
            }
            for (final AbstractInsnNode one : method.instructions.toArray()) {
                if (one.getOpcode() == INVOKEVIRTUAL && ((MethodInsnNode) one).name.equals(name)) {
                    method.instructions.insertBefore(one, list(new InsnNode(DUP2), this.call("impact", "(" + ENTITY + RAY + ")V")));
                    count++;
                }
            }
        }
        this.found("impact", count, 1);
    }

    /** Entities are carried along by structures and stopped by them, after the game has worked out what the world does. */
    private void move() {
        final MethodNode method = this.method("func_70091_d", "(Lnet/minecraft/entity/MoverType;DDD)V");
        final AbstractInsnNode[] all = method.instructions.toArray();
        int edges = 0;
        for (int i = 0; i + 1 < all.length; i++) {
            if (all[i].getOpcode() == INVOKEVIRTUAL && ((MethodInsnNode) all[i]).name.equals("func_184144_a") && next(all[i]) instanceof MethodInsnNode && ((MethodInsnNode) next(all[i])).name.equals("isEmpty")) {
                method.instructions.set(all[i], this.call("edge", "(" + WORLD + ENTITY + BOX + ")" + LIST));
                edges++;
            }
        }
        this.found("edge", edges, 1);

        AbstractInsnNode rest = null;
        final List<Integer> wanted = new ArrayList<>();
        for (final AbstractInsnNode one : method.instructions.toArray()) {
            if (rest == null) {
                if (one instanceof LdcInsnNode && "rest".equals(((LdcInsnNode) one).cst)) {
                    rest = one;
                }
            } else if (one.getOpcode() == DLOAD && ((VarInsnNode) one).var > 7 && wanted.size() < 3 && !wanted.contains(((VarInsnNode) one).var)
                    && next(one).getOpcode() == DLOAD && next(next(one)).getOpcode() == DCMPL) {
                // "wanted != real", first for x, then for z, then for y
                final int real = ((VarInsnNode) next(one)).var;
                if (real != new int[]{2, 6, 4}[wanted.size()]) {
                    break;
                }
                wanted.add(((VarInsnNode) one).var);
            }
        }
        if (rest == null || wanted.size() < 3) {
            this.found("collide", 0, 1);
            return;
        }
        method.instructions.insertBefore(rest, list(new VarInsnNode(ALOAD, 0), new VarInsnNode(DLOAD, wanted.get(0)), new VarInsnNode(DLOAD, wanted.get(2)), new VarInsnNode(DLOAD, wanted.get(1)),
                new VarInsnNode(DLOAD, 2), new VarInsnNode(DLOAD, 4), new VarInsnNode(DLOAD, 6), this.call("collide", "(" + ENTITY + "DDDDDD)V"),
                this.call("wayX", "()D"), new VarInsnNode(DSTORE, 2), this.call("wayY", "()D"), new VarInsnNode(DSTORE, 4), this.call("wayZ", "()D"), new VarInsnNode(DSTORE, 6)));
        method.instructions.insert(list(new VarInsnNode(ALOAD, 0), new VarInsnNode(ALOAD, 1), new VarInsnNode(DLOAD, 2), new VarInsnNode(DLOAD, 4), new VarInsnNode(DLOAD, 6),
                this.call("carry", "(" + ENTITY + "Lnet/minecraft/entity/MoverType;DDD)V"),
                this.call("wayX", "()D"), new VarInsnNode(DSTORE, 2), this.call("wayY", "()D"), new VarInsnNode(DSTORE, 4), this.call("wayZ", "()D"), new VarInsnNode(DSTORE, 6)));
        this.found("collide", 1, 1);
    }

    /** The next real instruction. */
    private static AbstractInsnNode next(final AbstractInsnNode one) {
        AbstractInsnNode next = one.getNext();
        while (next.getOpcode() < 0) {
            next = next.getNext();
        }
        return next;
    }
}
