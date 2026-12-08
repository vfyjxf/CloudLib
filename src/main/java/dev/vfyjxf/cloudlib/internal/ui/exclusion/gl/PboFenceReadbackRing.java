package dev.vfyjxf.cloudlib.internal.ui.exclusion.gl;

import org.jspecify.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.nio.ByteBuffer;

/**
 * Triple-buffered asynchronous PBO + {@code glFenceSync} + {@code glMapBufferRange} readback ring.
 * Uses pure OpenGL 3.2 Core (no persistent mapped buffers / GL 4.4 required), running identically
 * on macOS OpenGL 4.1 Core and Windows/Linux drivers with zero GPU-CPU pipeline stalls.
 */
final class PboFenceReadbackRing implements AutoCloseable {

    private static final int slotCount = 3;

    @FunctionalInterface
    interface ReadyFrameConsumer {
        void accept(ByteBuffer rgbaBytes, int gridW, int gridH, int screenWidth, int screenHeight, int cellSize);
    }

    private static final class Slot {
        int pbo;
        int allocatedBytes;
        long fence;
        boolean inFlight;
        int gridW;
        int gridH;
        int byteSize;
        int screenWidth;
        int screenHeight;
        int cellSize;
        long sequence;
    }

    private final Slot[] slots = new Slot[slotCount];
    private long nextSequence = 1L;
    private long completedCount;
    private long droppedCount;

    PboFenceReadbackRing() {
        for (int i = 0; i < slotCount; i++) {
            slots[i] = new Slot();
        }
    }

    boolean enqueueReadback(
        int gridFbo,
        int gridW,
        int gridH,
        int screenWidth,
        int screenHeight,
        int cellSize
    ) {
        Slot slot = findFreeSlot();
        if (slot == null) {
            droppedCount++;
            return false;
        }

        int byteSize = gridW * gridH * 4;
        int prevReadFbo = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        int prevPackAlign = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        try {
            if (slot.pbo == 0) {
                slot.pbo = GL15.glGenBuffers();
            }
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, slot.pbo);
            if (slot.allocatedBytes < byteSize) {
                GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, byteSize, GL15.GL_STREAM_READ);
                slot.allocatedBytes = byteSize;
            }
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, gridFbo);
            if (prevPackAlign != 4) {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
            }
            GL11.glReadPixels(0, 0, gridW, gridH, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, 0L);

            slot.gridW = gridW;
            slot.gridH = gridH;
            slot.byteSize = byteSize;
            slot.screenWidth = screenWidth;
            slot.screenHeight = screenHeight;
            slot.cellSize = cellSize;
            slot.sequence = nextSequence++;
            slot.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            slot.inFlight = slot.fence != 0L;
            if (slot.inFlight) {
                // Ensure the fence is kicked even in offscreen/non-swapping test frames.
                GL11.glFlush();
            }
            return slot.inFlight;
        } finally {
            if (prevPackAlign != 4) {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, prevPackAlign);
            }
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPbo);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevReadFbo);
        }
    }

    /**
     * Polls all in-flight fences with a zero-nanosecond timeout. If one or more readbacks have
     * completed, maps and delivers only the newest completed frame and recycles older slots.
     */
    boolean pollLatestReady(ReadyFrameConsumer consumer) {
        Slot newestReady = null;
        for (Slot slot : slots) {
            if (!slot.inFlight || slot.fence == 0L) {
                continue;
            }
            int status = GL32.glClientWaitSync(slot.fence, 0, 0L);
            if (status == GL32.GL_ALREADY_SIGNALED || status == GL32.GL_CONDITION_SATISFIED) {
                GL32.glDeleteSync(slot.fence);
                slot.fence = 0L;
                slot.inFlight = false;
                if (newestReady == null || slot.sequence > newestReady.sequence) {
                    newestReady = slot;
                }
            } else if (status == GL32.GL_WAIT_FAILED) {
                GL32.glDeleteSync(slot.fence);
                slot.fence = 0L;
                slot.inFlight = false;
            }
        }
        if (newestReady == null) {
            return false;
        }

        int prevPbo = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        try {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, newestReady.pbo);
            ByteBuffer mapped = GL30.glMapBufferRange(
                GL21.GL_PIXEL_PACK_BUFFER,
                0L,
                newestReady.byteSize,
                GL30.GL_MAP_READ_BIT
            );
            if (mapped != null) {
                try {
                    consumer.accept(
                        mapped,
                        newestReady.gridW,
                        newestReady.gridH,
                        newestReady.screenWidth,
                        newestReady.screenHeight,
                        newestReady.cellSize
                    );
                    completedCount++;
                    return true;
                } finally {
                    GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                }
            }
            return false;
        } finally {
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, prevPbo);
        }
    }

    void discardPending() {
        for (Slot slot : slots) {
            if (slot.fence != 0L) {
                GL32.glDeleteSync(slot.fence);
                slot.fence = 0L;
            }
            slot.inFlight = false;
        }
    }

    long completedCount() {
        return completedCount;
    }

    long droppedCount() {
        return droppedCount;
    }

    private @Nullable Slot findFreeSlot() {
        for (Slot slot : slots) {
            if (!slot.inFlight) {
                return slot;
            }
        }
        return null;
    }

    @Override
    public void close() {
        for (Slot slot : slots) {
            if (slot.fence != 0L) {
                GL32.glDeleteSync(slot.fence);
                slot.fence = 0L;
            }
            if (slot.pbo != 0) {
                GL15.glDeleteBuffers(slot.pbo);
                slot.pbo = 0;
            }
            slot.allocatedBytes = 0;
            slot.inFlight = false;
        }
    }
}
