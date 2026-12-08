package dev.vfyjxf.cloudlib.internal.ui.exclusion.gl;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * GLSL 150 core shader programs for early-stencil resolve and conservative two-stage max-reduction.
 * Compatible with OpenGL 3.2+ Core on Windows, Linux, and macOS (OpenGL 4.1 Core).
 */
final class ScreenStencilShaders implements AutoCloseable {

    private static final Logger logger = LoggerFactory.getLogger("CloudLib Stencil Shaders");

    private static final String fullscreenTriangleVs = """
            #version 150 core
            void main() {
                vec2 pos = vec2((gl_VertexID == 1) ? 3.0 : -1.0, (gl_VertexID == 2) ? 3.0 : -1.0);
                gl_Position = vec4(pos, 0.0, 1.0);
            }
            """;

    private static final String resolveFs = """
            #version 150 core
            out vec4 fragColor;
            void main() {
                fragColor = vec4(1.0);
            }
            """;

    private static final String reduce4xFs = """
            #version 150 core
            uniform sampler2D uMask;
            uniform ivec2 uFbSize;
            out vec4 fragColor;
            void main() {
                ivec2 base = ivec2(gl_FragCoord.xy) * 4;
                float any1 = 0.0;
                float any2 = 0.0;
                float all1 = 1.0;
                float covSum = 0.0;
                float count = 0.0;
                for (int dy = 0; dy < 4; dy++) {
                    int py = base.y + dy;
                    if (py >= uFbSize.y) {
                        break;
                    }
                    for (int dx = 0; dx < 4; dx++) {
                        int px = base.x + dx;
                        if (px >= uFbSize.x) {
                            break;
                        }
                        vec2 s = texelFetch(uMask, ivec2(px, py), 0).rg;
                        any1 = max(any1, s.r);
                        any2 = max(any2, s.g);
                        all1 = min(all1, s.r);
                        covSum += s.r;
                        count += 1.0;
                    }
                }
                float cov = count > 0.0 ? (covSum / count) : 0.0;
                fragColor = vec4(any1, any2, all1, cov);
            }
            """;

    private static final String reduceGridFs = """
            #version 150 core
            uniform sampler2D uMid;
            uniform ivec2 uMidSize;
            uniform vec2 uFbSize;
            uniform vec2 uGuiSize;
            uniform float uCellSize;
            out vec4 fragColor;
            void main() {
                // glReadPixels reads row 0 first, so gl_FragCoord.y == 0 maps to top-down GUI row 0.
                vec2 cell = floor(gl_FragCoord.xy);
                vec2 scale = uFbSize / max(uGuiSize, vec2(1.0));
                float fbLeft = cell.x * uCellSize * scale.x;
                float fbRight = (cell.x + 1.0) * uCellSize * scale.x;
                float fbTop = uFbSize.y - cell.y * uCellSize * scale.y;
                float fbBottom = uFbSize.y - (cell.y + 1.0) * uCellSize * scale.y;

                int px0 = clamp(int(floor(fbLeft)), 0, max(int(uFbSize.x) - 1, 0));
                int px1 = clamp(max(int(ceil(fbRight)) - 1, px0), 0, max(int(uFbSize.x) - 1, 0));
                int py0 = clamp(int(floor(fbBottom)), 0, max(int(uFbSize.y) - 1, 0));
                int py1 = clamp(max(int(ceil(fbTop)) - 1, py0), 0, max(int(uFbSize.y) - 1, 0));

                int mx0 = clamp(px0 / 4, 0, max(uMidSize.x - 1, 0));
                int mx1 = clamp(px1 / 4, 0, max(uMidSize.x - 1, 0));
                int my0 = clamp(py0 / 4, 0, max(uMidSize.y - 1, 0));
                int my1 = clamp(py1 / 4, 0, max(uMidSize.y - 1, 0));

                float any1 = 0.0;
                float any2 = 0.0;
                float all1 = 1.0;
                float covSum = 0.0;
                float count = 0.0;
                for (int my = my0; my <= my1; my++) {
                    for (int mx = mx0; mx <= mx1; mx++) {
                        vec4 s = texelFetch(uMid, ivec2(mx, my), 0);
                        any1 = max(any1, s.r);
                        any2 = max(any2, s.g);
                        all1 = min(all1, s.b);
                        covSum += s.a;
                        count += 1.0;
                    }
                }
                float cov = count > 0.0 ? (covSum / count) : 0.0;
                fragColor = vec4(any1, any2, all1, cov);
            }
            """;

    private int resolveProgram;
    private int reduce4xProgram;
    private int reduce4xMaskLoc = -1;
    private int reduce4xFbSizeLoc = -1;
    private int reduceGridProgram;
    private int reduceGridMidLoc = -1;
    private int reduceGridMidSizeLoc = -1;
    private int reduceGridFbSizeLoc = -1;
    private int reduceGridGuiSizeLoc = -1;
    private int reduceGridCellSizeLoc = -1;
    private boolean initialized;
    private boolean failed;

    boolean ensureCompiled() {
        if (initialized) {
            return true;
        }
        if (failed) {
            return false;
        }
        int vs = compileShader(GL20.GL_VERTEX_SHADER, fullscreenTriangleVs, "fullscreen_vs");
        if (vs == 0) {
            failed = true;
            return false;
        }
        try {
            resolveProgram = linkProgram(vs, resolveFs, "stencil_resolve");
            reduce4xProgram = linkProgram(vs, reduce4xFs, "stencil_reduce4x");
            reduceGridProgram = linkProgram(vs, reduceGridFs, "stencil_reduce_grid");
            if (resolveProgram == 0 || reduce4xProgram == 0 || reduceGridProgram == 0) {
                close();
                failed = true;
                return false;
            }
            reduce4xMaskLoc = GL20.glGetUniformLocation(reduce4xProgram, "uMask");
            reduce4xFbSizeLoc = GL20.glGetUniformLocation(reduce4xProgram, "uFbSize");
            reduceGridMidLoc = GL20.glGetUniformLocation(reduceGridProgram, "uMid");
            reduceGridMidSizeLoc = GL20.glGetUniformLocation(reduceGridProgram, "uMidSize");
            reduceGridFbSizeLoc = GL20.glGetUniformLocation(reduceGridProgram, "uFbSize");
            reduceGridGuiSizeLoc = GL20.glGetUniformLocation(reduceGridProgram, "uGuiSize");
            reduceGridCellSizeLoc = GL20.glGetUniformLocation(reduceGridProgram, "uCellSize");
            initialized = true;
            return true;
        } finally {
            GL20.glDeleteShader(vs);
        }
    }

    int resolveProgram() {
        return resolveProgram;
    }

    int reduce4xProgram() {
        return reduce4xProgram;
    }

    int reduce4xMaskLoc() {
        return reduce4xMaskLoc;
    }

    int reduce4xFbSizeLoc() {
        return reduce4xFbSizeLoc;
    }

    int reduceGridProgram() {
        return reduceGridProgram;
    }

    int reduceGridMidLoc() {
        return reduceGridMidLoc;
    }

    int reduceGridMidSizeLoc() {
        return reduceGridMidSizeLoc;
    }

    int reduceGridFbSizeLoc() {
        return reduceGridFbSizeLoc;
    }

    int reduceGridGuiSizeLoc() {
        return reduceGridGuiSizeLoc;
    }

    int reduceGridCellSizeLoc() {
        return reduceGridCellSizeLoc;
    }

    @Override
    public void close() {
        if (resolveProgram != 0) {
            GL20.glDeleteProgram(resolveProgram);
            resolveProgram = 0;
        }
        if (reduce4xProgram != 0) {
            GL20.glDeleteProgram(reduce4xProgram);
            reduce4xProgram = 0;
        }
        if (reduceGridProgram != 0) {
            GL20.glDeleteProgram(reduceGridProgram);
            reduceGridProgram = 0;
        }
        initialized = false;
    }

    private static int compileShader(int type, String source, String label) {
        int shader = GL20.glCreateShader(type);
        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);
        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetShaderInfoLog(shader);
            logger.warn("Failed to compile {}: {}", label, log);
            GL20.glDeleteShader(shader);
            return 0;
        }
        return shader;
    }

    private static int linkProgram(int vertexShader, String fragmentSource, String label) {
        int fs = compileShader(GL20.GL_FRAGMENT_SHADER, fragmentSource, label + "_fs");
        if (fs == 0) {
            return 0;
        }
        int program = GL20.glCreateProgram();
        GL20.glAttachShader(program, vertexShader);
        GL20.glAttachShader(program, fs);
        GL20.glLinkProgram(program);
        GL20.glDetachShader(program, vertexShader);
        GL20.glDetachShader(program, fs);
        GL20.glDeleteShader(fs);
        if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) == GL11.GL_FALSE) {
            String log = GL20.glGetProgramInfoLog(program);
            logger.warn("Failed to link {}: {}", label, log);
            GL20.glDeleteProgram(program);
            return 0;
        }
        return program;
    }
}
