package com.bbsdof.client;

import com.bbsdof.DofValues;
import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.textures.GpuTexture;
import mchorse.bbs_mod.BBSModClient;
import mchorse.bbs_mod.camera.Camera;
import mchorse.bbs_mod.client.BBSRendering;
import mchorse.bbs_mod.utils.clips.Clip;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.Framebuffer;
import net.minecraft.client.texture.GlTexture;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * Depth of field post-processing for camera clips.
 *
 * <p>Reads the colour and depth attachments of the framebuffer the world was
 * just drawn into, renders one full-screen bokeh pass into an owned FBO and
 * blits the result back.</p>
 *
 * <p>The blur comes from a thin lens model (1/f = 1/s + 1/s'), so the circle of
 * confusion of a point at {@code s} with the lens focused at {@code d} is
 * {@code A * f * |s - d| / (s * (d - f))} on the sensor. That keeps the falloff
 * the same shape a real lens has: a shallow focus band, a soft near field and a
 * far field that saturates.</p>
 *
 * <p>Focus used to be measured per pixel, which made the focus speed (an
 * effect of the lens moving over time, not of the scene) impossible to express.
 * It is now resolved by a separate 1x1 pass before the blur: that pass reads
 * the depth at the chosen spot, eases the previous focus distance towards it at
 * the clip's focus speed and stores the result in a one-pixel texture the blur
 * pass samples. When the bound clip changes the easing is skipped for a frame,
 * so a cut does not drag the old focus along with it.</p>
 *
 * <p>When Iris has a shader pack enabled the pass still runs on the world
 * framebuffer's depth, taking the DOF over from the pack. Packs that render
 * into their own targets may leave no readable depth behind; in that case the
 * pass stands down and says so once in the log instead of blurring the whole
 * frame uniformly.</p>
 *
 * <p>1.21.11 moved the projection matrix to the GPU and dropped
 * {@code Framebuffer.beginWrite()}/{@code fbo}, so the matrix is rebuilt from
 * {@code GameRenderer#getBasicProjectionMatrix} (same near/far and depth
 * convention as the world) and both ends of the write-back blit get a private
 * FBO, exactly like BBS' own snapshot blit does.</p>
 */
public class DofRenderer
{
    private static final Logger LOGGER = LoggerFactory.getLogger("bbsdof");

    /* Deepest mip level the gather can ask for; the shader clamps to the same
     * number and the texture stops its chain there. */
    private static final int GATHER_MAX_LEVEL = 6;

    private static final String VERTEX_SHADER = String.join("\n",
        "#version 150 core",
        "out vec2 vUv;",
        "void main()",
        "{",
        "    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);",
        "    vUv = (p + 1.0) * 0.5;",
        "    gl_Position = vec4(p, 0.0, 1.0);",
        "}"
    );

    /* The lens model shared by both passes: a metre-scale world seen through a
     * 50 mm f/2.1 lens on a 24 mm sensor. These constants are what make the
     * circle of confusion physical rather than an arbitrary power curve. */
    private static final String COC_FUNCTIONS = String.join("\n",
        "const float FAR_DISTANCE = 100000.0;",
        "const float LENS_FOCAL = 0.05;",
        "const float LENS_APERTURE = 0.024;",
        "const float SENSOR_HEIGHT = 0.024;",
        "",
        "/* Tilt-shift. Declared here because every pass that measures a radius",
        " * needs them: when uTilt is 1 the band decides the blur and the lens",
        " * model is skipped entirely. */",
        "uniform int uTilt;",
        "uniform int uTiltMode;",
        "uniform int uTiltFocus;",
        "uniform float uTiltOffset;",
        "uniform vec2 uTiltShift;",
        "uniform float uTiltAngle;",
        "uniform vec2 uTiltCorners[4];",
        "",
        "float linearDepth(vec2 uv)",
        "{",
        "    float d = texture(uDepth, uv).r;",
        "",
        "    if (d >= 0.999999)",
        "    {",
        "        return FAR_DISTANCE;",
        "    }",
        "",
        "    vec4 clip = vec4(uv * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);",
        "    vec4 view = uInvProj * clip;",
        "",
        "    return -view.z / max(view.w, 1.0e-6);",
        "}",
        "",
        "/* Radius, in pixels, of the defocus disc of a point at `distance` when",
        " * the lens is focused at `focus`. */",
        "float blurRadius(float distance, float focus)",
        "{",
        "    float s = max(distance, 0.06);",
        "    float d = max(focus, 0.06);",
        "    float coc = LENS_APERTURE * LENS_FOCAL * abs(s - d) / (s * max(d - LENS_FOCAL, 0.001));",
        "    float raw = coc / SENSOR_HEIGHT * uResolution.y * 0.5 * uBlur;",
        "",
        "    /* Soft knee instead of a hard clamp. A hard cap makes every distant",
        "     * surface land on exactly the same radius, which is what turns a high",
        "     * multiplier into one flat creamy wash; the knee still flattens out",
        "     * but keeps the layers ordered. */",
        "    return uMaxRadius * (1.0 - exp(-raw / uMaxRadius));",
        "}",
        "",
        "/* Signed distance to a directed edge, positive on the inside of the",
        " * quad whose corners run clockwise on screen. */",
        "float edgeDistance(vec2 a, vec2 b, vec2 p)",
        "{",
        "    vec2 delta = b - a;",
        "    float len = length(delta);",
        "",
        "    if (len < 1.0e-5)",
        "    {",
        "        return 0.0;",
        "    }",
        "",
        "    vec2 dir = delta / len;",
        "",
        "    return dot(p - a, vec2(-dir.y, dir.x));",
        "}",
        "",
        "/* Radius from the tilt band. The top edge and the bottom edge of the",
        " * quad are the two borders of the strip, and the mode decides which side",
        " * of them is sharp. No depth is involved: this is what makes the effect",
        " * screen-space, like a real tilt-shift lens. */",
        "float tiltBlur(vec2 uv)",
        "{",
        "    /* Rectangle mode always takes over; the other modes can be parked with",
        "     * the focus toggle while the band is being placed. */",
        "    if (uTiltFocus != 1 && uTiltMode != 3)",
        "    {",
        "        return 0.0;",
        "    }",
        "",
        "    /* The corners come from the preview, whose v runs down from the top of",
        "     * the picture, while the framebuffer texture's v runs up from the",
        "     * bottom. Flip once here so the band and the drawn quad agree. */",
        "    vec2 screen = vec2(uv.x, 1.0 - uv.y);",
        "",
        "    /* Rectangle: one axis aligned box, sharp inside and blurring outwards",
        "     * on all four sides. No angle, shift or amount is involved. */",
        "    if (uTiltMode == 3)",
        "    {",
        "        vec2 lo = min(min(uTiltCorners[0], uTiltCorners[1]), min(uTiltCorners[2], uTiltCorners[3]));",
        "        vec2 hi = max(max(uTiltCorners[0], uTiltCorners[1]), max(uTiltCorners[2], uTiltCorners[3]));",
        "        float outside = max(max(lo.x - screen.x, screen.x - hi.x), max(lo.y - screen.y, screen.y - hi.y));",
        "        float raw = max(outside, 0.0) * uResolution.y * 0.1 * uTiltOffset;",
        "",
        "        return uMaxRadius * (1.0 - exp(-raw / uMaxRadius));",
        "    }",
        "",
        "    /* Tilt rotates the band around the centre of the frame, so the quad is",
        "     * sampled in its own turned frame. Shift slides it afterwards. */",
        "    float a = radians(uTiltAngle);",
        "    float ca = cos(a);",
        "    float sa = sin(a);",
        "    vec2 p = mat2(ca, -sa, sa, ca) * (screen - 0.5 - uTiltShift) + 0.5;",
        "    float top = edgeDistance(uTiltCorners[0], uTiltCorners[1], p);",
        "    float bottom = edgeDistance(uTiltCorners[2], uTiltCorners[3], p);",
        "    float band = min(top, bottom);",
        "    float raw;",
        "",
        "    if (uTiltMode == 0)",
        "    {",
        "        /* Keep the strip sharp, blur away from it. */",
        "        raw = max(-band, 0.0);",
        "    }",
        "    else if (uTiltMode == 1)",
        "    {",
        "        /* Keep the middle line sharp and blur both ways. */",
        "        raw = abs(top - bottom) * 0.5;",
        "    }",
        "    else",
        "    {",
        "        /* Inverse: blur the strip and keep the rest. */",
        "        raw = max(band, 0.0);",
        "    }",
        "",
        "    raw = raw * uResolution.y * 0.1 * uTiltOffset;",
        "",
        "    return uMaxRadius * (1.0 - exp(-raw / uMaxRadius));",
        "}",
        "",
        "/* The one place both models meet: tilt-shift replaces the lens, it does",
        " * not stack on top of it. */",
        "float radiusAt(vec2 uv, float depth, float focus)",
        "{",
        "    if (uTilt == 1)",
        "    {",
        "        return tiltBlur(uv);",
        "    }",
        "",
        "    return blurRadius(depth, focus);",
        "}"
    );

    /* Pass 1, at half resolution: box filters the colour and packs the defocus
     * radius into alpha. The mip chain built from this texture is what the
     * gather below reads, so every tap is already smoothed at the right scale. */
    private static final String DOWNSAMPLE_FRAGMENT_SHADER = String.join("\n",
        "#version 150 core",
        "uniform sampler2D uColor;",
        "uniform sampler2D uDepth;",
        "uniform sampler2D uFocusTex;",
        "uniform mat4 uInvProj;",
        "uniform vec2 uTexel;",
        "uniform vec2 uResolution;",
        "uniform float uBlur;",
        "uniform float uMaxRadius;",
        "in vec2 vUv;",
        "out vec4 fragColor;",
        "",
        COC_FUNCTIONS,
        "",
        "void main()",
        "{",
        "    vec2 o = uTexel * 0.5;",
        "    vec3 color = (",
        "        texture(uColor, vUv + vec2(-o.x, -o.y)).rgb +",
        "        texture(uColor, vUv + vec2( o.x, -o.y)).rgb +",
        "        texture(uColor, vUv + vec2(-o.x,  o.y)).rgb +",
        "        texture(uColor, vUv + vec2( o.x,  o.y)).rgb",
        "    ) * 0.25;",
        "    float focus = max(texture(uFocusTex, vec2(0.5)).r, 0.06);",
        "    float radius = radiusAt(vUv, linearDepth(vUv), focus);",
        "",
        "    /* Normalised so 8 bits of alpha still resolve the whole range. */",
        "    fragColor = vec4(color, radius / uMaxRadius);",
        "}"
    );

    /* Pass 2, at half resolution: gathers the half resolution mip chain. A tap
     * reads the mip level whose texels already cover roughly the defocus disc,
     * so a small number of taps yields a smooth disc instead of the visible
     * speckle an unprefiltered spiral leaves when the radius gets big.
     *
     * <p>Three things keep a large radius from collapsing into a uniform wash.
     * The centre tap is read at the same prefiltered level as the rest, so the
     * disc has no sharp ghost in its middle. Every tap derives its own radius
     * from its own depth instead of the filtered alpha, so two depth layers are
     * never averaged into one circle. And nearer taps are weighted up, which is
     * the cheap stand-in for the occlusion a real lens performs.</p>
     *
     * <p>This is the expensive pass, and the bokeh it produces is low frequency
     * by definition, so it runs at half resolution like the downsample before
     * it. That is a fourfold cut in the number of taps per output pixel, which
     * matters a lot when a shader pack already has the GPU busy; the composite
     * picks the result back up at full resolution.</p> */
    private static final String GATHER_FRAGMENT_SHADER = String.join("\n",
        "#version 150 core",
        "uniform sampler2D uBlurred;",
        "uniform sampler2D uDepth;",
        "uniform sampler2D uFocusTex;",
        "uniform mat4 uInvProj;",
        "uniform vec2 uTexel;",
        "uniform vec2 uResolution;",
        "uniform float uBlur;",
        "uniform float uMaxRadius;",
        "uniform int uTaps;",
        "in vec2 vUv;",
        "out vec4 fragColor;",
        "",
        COC_FUNCTIONS,
        "",
        "float hash(vec2 p)",
        "{",
        "    return fract(sin(dot(p, vec2(12.9898, 78.233))) * 43758.5453);",
        "}",
        "",
        "void main()",
        "{",
        "    float focus = max(texture(uFocusTex, vec2(0.5)).r, 0.06);",
        "    float depth = linearDepth(vUv);",
        "    float radius = radiusAt(vUv, depth, focus);",
        "    float halfRadius = radius * 0.5;",
        "",
        "    if (halfRadius < 0.35)",
        "    {",
        "        fragColor = vec4(textureLod(uBlurred, vUv, 0.0).rgb, 1.0);",
        "        return;",
        "    }",
        "",
        "    /* Base level keeps the disc smooth, a shallower level puts the",
        "     * silhouette of what is being blurred back into it. Sampling only",
        "     * the deep level is what reads as a layer of cream at big radii. */",
        "    float level = clamp(log2(max(halfRadius, 1.0)) - 1.0, 0.0, 6.0);",
        "    float detail = max(level - 2.0, 0.0);",
        "    float rot = hash(gl_FragCoord.xy) * 6.2831853;",
        "    vec2 halfTexel = uTexel * 2.0;",
        "    /* The tap count is a setting: a low one leaves visible texture in the",
        "     * disc, a high one smooths it out and costs more per pixel. The loop",
        "     * bound is the compile time maximum, the uniform trims the tail off. */",
        "    const int MAX_TAPS = " + DofValues.SAMPLES_MAX + ";",
        "    int taps = clamp(uTaps, " + DofValues.SAMPLES_MIN + ", MAX_TAPS);",
        "    const float GOLDEN = 2.39996323;",
        "",
        "    /* The centre is read at the same prefiltered level as the taps;",
        "     * reading it sharp would leave a crisp copy of the scene in the",
        "     * middle of every defocus disc. */",
        "    vec3 sum = textureLod(uBlurred, vUv, level).rgb;",
        "    float weight = 1.0;",
        "",
        "    for (int i = 0; i < MAX_TAPS; i++)",
        "    {",
        "        if (i >= taps)",
        "        {",
        "            break;",
        "        }",
        "",
        "        float fi = float(i) + 0.5;",
        "        float r = sqrt(fi / float(taps)) * halfRadius;",
        "        float a = fi * GOLDEN + rot;",
        "        vec2 uv = clamp(vUv + vec2(cos(a), sin(a)) * r * halfTexel, vec2(0.0015), vec2(0.9985));",
        "        vec3 tap = mix(textureLod(uBlurred, uv, level).rgb, textureLod(uBlurred, uv, detail).rgb, 0.45);",
        "        float tapDepth = linearDepth(uv);",
        "",
        "        /* A sample only reaches this pixel if its own disc is big enough",
        "         * to cover the distance, which stops a sharp foreground from",
        "         * bleeding into a blurred background and vice versa. */",
        "        float w = clamp(min(radiusAt(uv, tapDepth, focus), radius) * 0.5 - r + 1.0, 0.0, 1.0);",
        "",
        "        /* Nearer surfaces hide farther ones. Without this a foreground",
        "         * object and the field behind it average into the same mush. */",
        "        w *= tapDepth < depth * 0.85 ? 2.5 : 1.0;",
        "",
        "        /* Bright points keep a visible disc instead of dissolving into",
        "         * the average, which is what makes defocused lights look like",
        "         * bokeh and not like a smear. */",
        "        float lum = dot(tap, vec3(0.2126, 0.7152, 0.0722));",
        "        float hl = max(lum - 0.6, 0.0);",
        "        w *= 1.0 + hl * hl * 8.0;",
        "",
        "        sum += tap * w;",
        "        weight += w;",
        "    }",
        "",
        "    fragColor = vec4(sum / weight, 1.0);",
        "}"
    );

    /* Pass 3, at full resolution but only a handful of fetches: reads the sharp
     * frame, the upsampled bokeh and this pixel's own depth, and fades between
     * them. The fade is per pixel at full resolution, so the edge between the
     * focus band and the defocused field stays a smooth gradient instead of a
     * staircase, while the expensive part only ran at half resolution. */
    private static final String COMPOSITE_FRAGMENT_SHADER = String.join("\n",
        "#version 150 core",
        "uniform sampler2D uColor;",
        "uniform sampler2D uDepth;",
        "uniform sampler2D uBokeh;",
        "uniform sampler2D uFocusTex;",
        "uniform mat4 uInvProj;",
        "uniform vec2 uResolution;",
        "uniform float uBlur;",
        "uniform float uMaxRadius;",
        "in vec2 vUv;",
        "out vec4 fragColor;",
        "",
        COC_FUNCTIONS,
        "",
        "void main()",
        "{",
        "    vec3 sharp = texture(uColor, vUv).rgb;",
        "    float focus = max(texture(uFocusTex, vec2(0.5)).r, 0.06);",
        "    float radius = radiusAt(vUv, linearDepth(vUv), focus);",
        "",
        "    if (radius < 0.35)",
        "    {",
        "        fragColor = vec4(sharp, 1.0);",
        "        return;",
        "    }",
        "",
        "    /* Fade in over the first couple of pixels of defocus, so the edge",
        "     * between the focus band and the blurred field is a gradient and",
        "     * not a hard contour. */",
        "    float t = smoothstep(0.35, 1.75, radius);",
        "    vec3 blurred = texture(uBokeh, vUv).rgb;",
        "",
        "    fragColor = vec4(mix(sharp, blurred, t), 1.0);",
        "}"
    );

    /**
     * Resolves where the lens is focused, once per frame, into a 1x1 texture.
     *
     * <p>Doing it here rather than per pixel is what makes the focusing behave
     * like a lens: the distance moves towards its target at the clip's focus
     * speed instead of snapping the moment the scene changes. The previous
     * distance is read back from the texture written last frame, so nothing is
     * copied to the CPU.</p>
     */
    private static final String FOCUS_FRAGMENT_SHADER = String.join("\n",
        "#version 150 core",
        "uniform sampler2D uDepth;",
        "uniform sampler2D uPrev;",
        "uniform mat4 uInvProj;",
        "uniform float uFocus;",
        "uniform int uMode;",
        "uniform vec2 uPoint;",
        "uniform float uSpeed;",
        "uniform float uDt;",
        "uniform float uSnap;",
        "out vec4 fragColor;",
        "",
        "const float FAR_DISTANCE = 100000.0;",
        "",
        "float linearDepth(vec2 uv)",
        "{",
        "    float d = texture(uDepth, clamp(uv, vec2(0.001), vec2(0.999))).r;",
        "",
        "    if (d >= 0.999999)",
        "    {",
        "        return FAR_DISTANCE;",
        "    }",
        "",
        "    vec4 clip = vec4(clamp(uv, vec2(0.001), vec2(0.999)) * 2.0 - 1.0, d * 2.0 - 1.0, 1.0);",
        "    vec4 view = uInvProj * clip;",
        "",
        "    return -view.z / max(view.w, 1.0e-6);",
        "}",
        "",
        "/* Nine probes around the frame centre. Which of them counts is the mode's",
        " * choice: centre spot, centre region, nearest subject, farthest surface or",
        " * the average of everything that is not sky. */",
        "float autoFocus()",
        "{",
        "    float total = 0.0;",
        "    float count = 0.0;",
        "    float nearest = FAR_DISTANCE;",
        "    float farthest = 0.0;",
        "",
        "    for (int y = 0; y < 3; y++)",
        "    {",
        "        for (int x = 0; x < 3; x++)",
        "        {",
        "            vec2 grid = vec2(float(x), float(y)) - 1.0;",
        "            vec2 uv;",
        "",
        "            if (uMode == 1) uv = vec2(0.5) + grid * 0.02;",
        "            else if (uMode == 2) uv = vec2(0.5) + grid * 0.12;",
        "            else uv = vec2(0.5) + grid * 0.40;",
        "",
        "            float dist = linearDepth(uv);",
        "",
        "            if (dist >= FAR_DISTANCE)",
        "            {",
        "                continue;",
        "            }",
        "",
        "            total += dist;",
        "            count += 1.0;",
        "            nearest = min(nearest, dist);",
        "            farthest = max(farthest, dist);",
        "        }",
        "    }",
        "",
        "    if (count < 0.5)",
        "    {",
        "        return FAR_DISTANCE;",
        "    }",
        "",
        "    if (uMode == 3) return nearest;",
        "    if (uMode == 4) return farthest;",
        "",
        "    return total / count;",
        "}",
        "",
        "/* The half-automatic mode: the average depth of a small block around the",
        " * spot clicked in the preview. -1 means it is all sky, in which case the",
        " * caller keeps the distance it already had. */",
        "float pointFocus()",
        "{",
        "    float total = 0.0;",
        "    float count = 0.0;",
        "",
        "    for (int y = 0; y < 5; y++)",
        "    {",
        "        for (int x = 0; x < 5; x++)",
        "        {",
        "            vec2 uv = uPoint + (vec2(float(x), float(y)) - 2.0) * 0.01;",
        "            float dist = linearDepth(uv);",
        "",
        "            if (dist >= FAR_DISTANCE)",
        "            {",
        "                continue;",
        "            }",
        "",
        "            total += dist;",
        "            count += 1.0;",
        "        }",
        "    }",
        "",
        "    return count < 0.5 ? -1.0 : total / count;",
        "}",
        "",
        "void main()",
        "{",
        "    float target;",
        "",
        "    if (uMode == 0) target = max(uFocus, 0.06);",
        "    else if (uMode == 6) target = pointFocus();",
        "    else target = autoFocus();",
        "",
        "    float prev = texture(uPrev, vec2(0.5)).r;",
        "    bool valid = prev > 0.0;",
        "",
        "    if (target <= 0.0)",
        "    {",
        "        target = valid ? prev : FAR_DISTANCE;",
        "    }",
        "",
        "    float factor = (uSnap > 0.5 || uSpeed <= 0.0) ? 1.0 : 1.0 - exp(-uSpeed * uDt);",
        "    float focus = valid ? mix(prev, target, factor) : target;",
        "",
        "    fragColor = vec4(focus, 0.0, 0.0, 1.0);",
        "}"
    );

    private static int framebuffer = -1;
    private static int writeFramebuffer = -1;
    private static int colorTexture = -1;
    private static int width = -1;
    private static int height = -1;

    private static int program = -1;
    private static int vao = -1;

    /* Downsample pass: half-resolution colour with the radius packed in alpha.
     * Its mip chain is what the gather pass reads, so the taps are already
     * prefiltered at the scale of the defocus disc. */
    private static int dofProgram = -1;
    private static int dofFramebuffer = -1;
    private static int dofTexture = -1;
    private static int dofWidth = -1;
    private static int dofHeight = -1;

    /* Gather pass: the same half resolution, holding the finished bokeh. */
    private static int gatherFramebuffer = -1;
    private static int bokehTexture = -1;

    /* Composite pass: full resolution, mixes the sharp frame with the bokeh. */
    private static int compositeProgram = -1;

    /* Focus pass: a program of its own, one FBO and two one-pixel textures that
     * take turns being the previous and the next focus distance. */
    private static int focusProgram = -1;
    private static int focusFramebuffer = -1;
    private static final int[] focusTextures = {-1, -1};
    private static int focusRead;
    private static int focusGeneration = -1;
    private static long focusStamp;

    /** Last distance to a followed replay, kept while the actor is out of view. */
    private static float lastEntityDistance = -1F;
    /** The replay that distance belongs to, so a newly picked actor is not focused at it. */
    private static String lastEntityId = "";

    /* Gather pass uniforms. */
    private static int guBlurred = -1;
    private static int guDepth = -1;
    private static int guFocusTex = -1;
    private static int guInvProj = -1;
    private static int guTexel = -1;
    private static int guResolution = -1;
    private static int guBlur = -1;
    private static int guMaxRadius = -1;
    private static int guTaps = -1;

    /* Composite pass uniforms. */
    private static int cuColor = -1;
    private static int cuDepth = -1;
    private static int cuBokeh = -1;
    private static int cuFocusTex = -1;
    private static int cuInvProj = -1;
    private static int cuResolution = -1;
    private static int cuBlur = -1;
    private static int cuMaxRadius = -1;

    private static int duColor = -1;
    private static int duDepth = -1;
    private static int duFocusTex = -1;
    private static int duInvProj = -1;
    private static int duTexel = -1;
    private static int duResolution = -1;
    private static int duBlur = -1;
    private static int duMaxRadius = -1;

    /* Tilt-shift uniforms, one slot per program: state, mode, focus enabled,
     * strength, screen shift and the four band corners (packed as vec2). */
    private static final int TILT_TILT = 0;
    private static final int TILT_MODE = 1;
    private static final int TILT_FOCUS = 2;
    private static final int TILT_OFFSET = 3;
    private static final int TILT_SHIFT = 4;
    private static final int TILT_CORNERS = 5;
    private static final int TILT_ANGLE = 6;
    private static final int[] guTilt = {-1, -1, -1, -1, -1, -1, -1};
    private static final int[] cuTilt = {-1, -1, -1, -1, -1, -1, -1};
    private static final int[] duTilt = {-1, -1, -1, -1, -1, -1, -1};
    private static final float[] TILT_CORNERS_SCRATCH = new float[8];

    private static int fuDepth = -1;
    private static int fuPrev = -1;
    private static int fuInvProj = -1;
    private static int fuFocus = -1;
    private static int fuMode = -1;
    private static int fuPoint = -1;
    private static int fuSpeed = -1;
    private static int fuDt = -1;
    private static int fuSnap = -1;

    private static boolean broken;

    /* Diagnostic aid, see {@link #debugLog}. */
    private static final boolean DEBUG = Boolean.getBoolean("bbsdof.debug");
    private static long debugStamp;
    private static int debugFramebuffer = -1;

    /* Shader pack bookkeeping, see {@link #irisDepthUsable}. */
    private static long irisStamp;
    private static boolean irisUsable;
    private static boolean irisWarned;

    public static void render()
    {
        if (broken)
        {
            return;
        }

        MinecraftClient mc = MinecraftClient.getInstance();

        if (mc.world == null || mc.player == null)
        {
            return;
        }

        /* Resolved from the clip by {@code DofState} when it was applied, which
         * is also where the keyframe tracks were evaluated. */
        Clip clip = DofState.clip;

        if (clip == null)
        {
            return;
        }

        int mode = DofState.mode;
        float focusDistance = DofState.focusDistance;
        float focusSpeed = DofState.focusSpeed;
        float blur = DofState.blur * DofState.strength;

        /* Tracked point focus: the anchor is a fixed world position, so the
         * distance to it is measured on the CPU from the camera that is being
         * rendered. The shader then treats it exactly like a manual distance,
         * which keeps the focus on the block while the camera moves. An anchor
         * behind the lens has nothing to focus on, so the screen-space point
         * measurement stands in for it.
         *
         * A replay picked in the entity list wins over the clicked block: the
         * focus follows the actor's interpolated position instead, so it stays
         * on the model while the model walks and the camera moves. When the
         * actor is momentarily out of view the last distance is kept, which is
         * the closest thing to having it in frame. */
        if (mode == DofValues.MODE_POINT && DofState.track)
        {
            if (!DofState.entityId.isEmpty())
            {
                if (!DofState.entityId.equals(lastEntityId))
                {
                    lastEntityId = DofState.entityId;
                    lastEntityDistance = -1F;
                }

                if (DofState.entityId.equals(DofState.entitySeen))
                {
                    float distance = anchorDistance(DofState.entityX, DofState.entityY + 1D, DofState.entityZ);

                    if (distance > 0F)
                    {
                        lastEntityDistance = distance;
                    }
                }

                mode = DofValues.MODE_MANUAL;
                focusDistance = lastEntityDistance > 0F ? lastEntityDistance : DofValues.FOCUS_DISTANCE_MAX;
            }
            else if (DofState.pointSet)
            {
                float tracked = anchorDistance(DofState.pointX, DofState.pointY, DofState.pointZ);

                if (tracked > 0F)
                {
                    mode = DofValues.MODE_MANUAL;
                    focusDistance = tracked;
                }
            }
        }

        /* Tilt-shift replaces the lens model, so its own strength decides
         * whether there is anything to do. The rectangle mode always takes
         * over; the other modes stand down while the lens is focusing on a
         * clicked point, so point focusing keeps working. */
        boolean tiltOn = tiltActive();

        if (!tiltOn && blur <= 0.0001F)
        {
            return;
        }

        Framebuffer source = mc.getFramebuffer();

        if (source == null)
        {
            return;
        }

        int depthTexture = textureId(source.getDepthAttachment());
        int colorAttachment = textureId(source.getColorAttachment());

        if (depthTexture <= 0 || colorAttachment <= 0)
        {
            return;
        }

        int w = source.textureWidth;
        int h = source.textureHeight;

        if (w <= 0 || h <= 0)
        {
            return;
        }

        /* The engine's projection lives in a GPU buffer now. Rebuilding it with
         * the same near/far planes and the same depth convention is enough for
         * depth reconstruction: the FOV only scales x/y, never the z mapping. */
        Matrix4f projection = mc.gameRenderer.getBasicProjectionMatrix(70F);

        if (projection == null)
        {
            return;
        }

        Matrix4f inverse = new Matrix4f(projection).invert();

        if (DEBUG)
        {
            debugLog(clip, mode, focusDistance, blur, depthTexture, w, h, inverse);
        }

        /* The film editor's orbit camera renders orthographically; there is no
         * meaningful focus distance in that projection, so leave it alone. */
        if (BBSRendering.isOrthoActive())
        {
            return;
        }

        if (BBSRendering.isIrisShadersEnabled() && !irisDepthUsable(depthTexture, w, h))
        {
            return;
        }

        ensure(w, h);

        if (broken || framebuffer <= 0)
        {
            return;
        }

        long now = System.nanoTime();
        float dt = focusStamp == 0L ? 1F / 60F : Math.min((now - focusStamp) / 1.0e9F, 0.25F);

        focusStamp = now;

        /* A cut to another clip is a new lens position, not a focus pull. */
        boolean snap = focusGeneration != DofState.generation;

        focusGeneration = DofState.generation;

        int previousProgram = GL20.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int previousVao = GL30.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int previousActiveTexture = GL13.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        int previousRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int previousDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int[] previousViewport = new int[4];

        GL11.glGetIntegerv(GL11.GL_VIEWPORT, previousViewport);

        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        int previousTexture0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        int previousTexture1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        int previousTexture2 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        GlStateManager._activeTexture(GL13.GL_TEXTURE3);
        int previousTexture3 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);

        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);

        float[] matrix = new float[16];

        inverse.get(matrix);

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GlStateManager._viewport(0, 0, w, h);
        GlStateManager._disableDepthTest();
        GlStateManager._depthMask(false);
        GlStateManager._disableBlend();
        GlStateManager._disableCull();
        GlStateManager._disableScissorTest();

        /* Focus pass: resolves where the lens is pointing at for this frame.
         * Its output is one pixel, so the blur pass below can sample it like a
         * uniform without ever touching the CPU. */
        int focusWrite = 1 - focusRead;

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, focusFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, focusTextures[focusWrite], 0);
        GlStateManager._viewport(0, 0, 1, 1);
        GlStateManager._glUseProgram(focusProgram);
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._bindTexture(depthTexture);
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        GlStateManager._bindTexture(focusTextures[focusRead]);

        GL20.glUniform1i(fuDepth, 1);
        GL20.glUniform1i(fuPrev, 2);
        GL20.glUniformMatrix4fv(fuInvProj, false, matrix);
        GL20.glUniform1f(fuFocus, focusDistance);
        GL20.glUniform1i(fuMode, mode);
        /* Stored in preview space (origin top left), sampled as GL uv. */
        GL20.glUniform2f(fuPoint, DofState.pointU, 1F - DofState.pointV);
        GL20.glUniform1f(fuSpeed, focusSpeed);
        GL20.glUniform1f(fuDt, dt);
        GL20.glUniform1f(fuSnap, snap ? 1F : 0F);

        GlStateManager._glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GlStateManager._glBindVertexArray(previousVao);

        focusRead = focusWrite;

        float maxRadius = Math.min(h * 0.12F, 140F);

        /* Pass 1, half resolution: box filters the colour and writes the radius
         * into alpha, so the mip chain built from it is already smoothed at the
         * scale of the disc each pixel needs. */
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, dofFramebuffer);
        GlStateManager._viewport(0, 0, dofWidth, dofHeight);
        GlStateManager._glUseProgram(dofProgram);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(colorAttachment);
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._bindTexture(depthTexture);
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        GlStateManager._bindTexture(focusTextures[focusRead]);

        GL20.glUniform1i(duColor, 0);
        GL20.glUniform1i(duDepth, 1);
        GL20.glUniform1i(duFocusTex, 2);
        GL20.glUniformMatrix4fv(duInvProj, false, matrix);
        GL20.glUniform2f(duTexel, 1F / w, 1F / h);
        GL20.glUniform2f(duResolution, w, h);
        GL20.glUniform1f(duBlur, blur);
        GL20.glUniform1f(duMaxRadius, maxRadius);
        bindTiltUniforms(duTilt);

        GlStateManager._glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GlStateManager._glBindVertexArray(previousVao);

        GlStateManager._activeTexture(GL13.GL_TEXTURE3);
        GlStateManager._bindTexture(dofTexture);
        GL30.glGenerateMipmap(GL11.GL_TEXTURE_2D);

        /* Pass 2, half resolution: gathers the prefiltered chain with one mip
         * level per tap, which is what turns the speckle into a smooth disc. */
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, gatherFramebuffer);
        GlStateManager._viewport(0, 0, dofWidth, dofHeight);
        GlStateManager._glUseProgram(program);

        GL20.glUniform1i(guBlurred, 3);
        GL20.glUniform1i(guDepth, 1);
        GL20.glUniform1i(guFocusTex, 2);
        GL20.glUniformMatrix4fv(guInvProj, false, matrix);
        GL20.glUniform2f(guTexel, 1F / w, 1F / h);
        GL20.glUniform2f(guResolution, w, h);
        GL20.glUniform1f(guBlur, blur);
        GL20.glUniform1f(guMaxRadius, maxRadius);
        GL20.glUniform1i(guTaps, Math.max(DofValues.SAMPLES_MIN, Math.min(DofState.samples, DofValues.SAMPLES_MAX)));
        bindTiltUniforms(guTilt);

        GlStateManager._glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GlStateManager._glBindVertexArray(previousVao);

        /* Pass 3, full resolution: three fetches per pixel, the fade between the
         * sharp frame and the bokeh is what keeps the focus edge smooth. */
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GlStateManager._viewport(0, 0, w, h);
        GlStateManager._glUseProgram(compositeProgram);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(colorAttachment);
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._bindTexture(depthTexture);
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        GlStateManager._bindTexture(focusTextures[focusRead]);
        GlStateManager._activeTexture(GL13.GL_TEXTURE3);
        GlStateManager._bindTexture(bokehTexture);

        GL20.glUniform1i(cuColor, 0);
        GL20.glUniform1i(cuDepth, 1);
        GL20.glUniform1i(cuFocusTex, 2);
        GL20.glUniform1i(cuBokeh, 3);
        GL20.glUniformMatrix4fv(cuInvProj, false, matrix);
        GL20.glUniform2f(cuResolution, w, h);
        GL20.glUniform1f(cuBlur, blur);
        GL20.glUniform1f(cuMaxRadius, maxRadius);
        bindTiltUniforms(cuTilt);

        GlStateManager._glBindVertexArray(vao);
        GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, 3);
        GlStateManager._glBindVertexArray(previousVao);

        GlStateManager._glUseProgram(previousProgram);
        GlStateManager._activeTexture(GL13.GL_TEXTURE3);
        GlStateManager._bindTexture(previousTexture3);
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        GlStateManager._bindTexture(previousTexture2);
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._bindTexture(previousTexture1);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(previousTexture0);
        GlStateManager._activeTexture(previousActiveTexture);

        /* Copy the pass back into the framebuffer the world was drawn into, so
         * everything drawn after this (HUD, BBS' export blit) sees the result.
         * 1.21.11 has no Framebuffer#beginWrite()/#fbo, so the destination is a
         * private FBO with the source's own colour texture attached. */
        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, framebuffer);
        GL30.glReadBuffer(GL30.GL_COLOR_ATTACHMENT0);
        GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, writeFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_DRAW_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorAttachment, 0);
        GL11.glDrawBuffer(GL30.GL_COLOR_ATTACHMENT0);

        boolean[] mask = readColorMask();

        GlStateManager._colorMask(true, true, true, true);
        GlStateManager._glBlitFrameBuffer(0, 0, w, h, 0, 0, w, h, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);
        GlStateManager._colorMask(mask[0], mask[1], mask[2], mask[3]);

        /* Restore through GlStateManager (not raw GL) so its cached read/write
         * bindings stay in sync with what is actually bound. */
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previousRead);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousDraw);
        GlStateManager._viewport(previousViewport[0], previousViewport[1], previousViewport[2], previousViewport[3]);

        if (depthTest) GlStateManager._enableDepthTest(); else GlStateManager._disableDepthTest();

        GlStateManager._depthMask(depthMask);

        if (blend) GlStateManager._enableBlend(); else GlStateManager._disableBlend();
        if (cull) GlStateManager._enableCull(); else GlStateManager._disableCull();
        if (scissor) GlStateManager._enableScissorTest(); else GlStateManager._disableScissorTest();
    }

    /** Fetches the tilt uniforms of a blur program. */
    private static void loadTiltUniforms(int program, int[] out)
    {
        out[TILT_TILT] = GL20.glGetUniformLocation(program, "uTilt");
        out[TILT_MODE] = GL20.glGetUniformLocation(program, "uTiltMode");
        out[TILT_FOCUS] = GL20.glGetUniformLocation(program, "uTiltFocus");
        out[TILT_OFFSET] = GL20.glGetUniformLocation(program, "uTiltOffset");
        out[TILT_SHIFT] = GL20.glGetUniformLocation(program, "uTiltShift");
        out[TILT_CORNERS] = GL20.glGetUniformLocation(program, "uTiltCorners");
        out[TILT_ANGLE] = GL20.glGetUniformLocation(program, "uTiltAngle");
    }

    /**
     * Whether tilt-shift is currently driving the defocus.
     *
     * <p>The rectangle mode is the simple one and always wins, because there is
     * nothing else to set. The other modes give way while the lens is in point
     * focus mode: taking over there would leave every click on the preview
     * without any visible effect.</p>
     */
    private static boolean tiltActive()
    {
        if (!DofState.tilt)
        {
            return false;
        }

        boolean rect = DofState.tiltMode == DofValues.TILT_MODE_RECT;

        if (!rect && (!DofState.tiltFocus || DofState.mode == DofValues.MODE_POINT))
        {
            return false;
        }

        return tiltStrength() > 0.0001F;
    }

    /**
     * The blur amount the tilt pass should use. The rectangle mode has no
     * amount control, so it runs at full clip strength instead of inheriting a
     * value the user cannot see.
     */
    private static float tiltStrength()
    {
        if (!DofState.tilt)
        {
            return 0F;
        }

        if (DofState.tiltMode == DofValues.TILT_MODE_RECT)
        {
            return DofState.strength;
        }

        return DofState.tiltOffset * DofState.strength;
    }

    /**
     * Uploads the tilt state to one program. The offset carries the clip's
     * strength envelope, so a faded clip fades the band with it.
     */
    private static void bindTiltUniforms(int[] loc)
    {
        GL20.glUniform1i(loc[TILT_TILT], tiltActive() ? 1 : 0);
        GL20.glUniform1i(loc[TILT_MODE], DofState.tiltMode);
        GL20.glUniform1i(loc[TILT_FOCUS], DofState.tiltFocus ? 1 : 0);
        GL20.glUniform1f(loc[TILT_OFFSET], tiltStrength());
        GL20.glUniform2f(
            loc[TILT_SHIFT],
            DofState.tiltShift ? DofState.tiltShiftX : 0F,
            DofState.tiltShift ? DofState.tiltShiftY : 0F
        );
        GL20.glUniform1f(loc[TILT_ANGLE], DofState.tiltAngle);

        TILT_CORNERS_SCRATCH[0] = DofState.tiltX0;
        TILT_CORNERS_SCRATCH[1] = DofState.tiltY0;
        TILT_CORNERS_SCRATCH[2] = DofState.tiltX1;
        TILT_CORNERS_SCRATCH[3] = DofState.tiltY1;
        TILT_CORNERS_SCRATCH[4] = DofState.tiltX2;
        TILT_CORNERS_SCRATCH[5] = DofState.tiltY2;
        TILT_CORNERS_SCRATCH[6] = DofState.tiltX3;
        TILT_CORNERS_SCRATCH[7] = DofState.tiltY3;

        GL20.glUniform2fv(loc[TILT_CORNERS], TILT_CORNERS_SCRATCH);
    }

    /**
     * Distance along the lens axis from the film camera to the tracked anchor,
     * or a negative value when the anchor sits behind it. The view is rebuilt
     * from the camera's rotation the same way {@code Camera.updateView} does,
     * so roll, pitch and yaw all take part.
     */
    private static float anchorDistance(double x, double y, double z)
    {
        Camera camera = BBSModClient.getCameraController().camera;

        if (camera == null)
        {
            return -1F;
        }

        Matrix4f view = new Matrix4f()
            .identity()
            .rotateZ(camera.rotation.z)
            .rotateX(camera.rotation.x)
            .rotateY(camera.rotation.y);

        Vector4f relative = new Vector4f(
            (float) (x - camera.position.x),
            (float) (y - camera.position.y),
            (float) (z - camera.position.z),
            0F
        ).mul(view);

        float distance = -relative.z;

        return distance > DofValues.FOCUS_DISTANCE_MIN ? Math.min(distance, DofValues.FOCUS_DISTANCE_MAX) : -1F;
    }

    private static int textureId(GpuTexture texture)
    {
        return texture instanceof GlTexture glTexture ? glTexture.getGlId() : -1;
    }

    /**
     * A shader pack may leave the world framebuffer without usable depth. Taking
     * the pass over anyway would treat every pixel as sky and blur the frame
     * uniformly, so the depth is probed first (at most once every two seconds)
     * and the pass only runs when there is real geometry behind it.
     */
    private static boolean irisDepthUsable(int depthTexture, int w, int h)
    {
        long now = System.currentTimeMillis();

        if (irisStamp != 0L && now - irisStamp < 2000L)
        {
            return irisUsable;
        }

        irisStamp = now;

        float[][] points = {{0.5F, 0.5F}, {0.5F, 0.25F}, {0.5F, 0.75F}, {0.25F, 0.5F}, {0.75F, 0.5F}};
        float[] raw = readDepths(depthTexture, w, h, points);

        irisUsable = false;

        for (float value : raw)
        {
            if (value >= 0F && value < 0.999999F)
            {
                irisUsable = true;

                break;
            }
        }

        if (!irisUsable && !irisWarned)
        {
            irisWarned = true;

            LOGGER.info("[bbsdof] A shader pack is active but the world framebuffer has no readable depth; skipping depth of field. Disable the pack's own DOF so it does not blur twice if it has one.");
        }

        return irisUsable;
    }

    /**
     * Launch with {@code -Dbbsdof.debug=true} to have the pass report, once a
     * second, both the clip values it is about to use and the depth it can
     * actually read from the world framebuffer.
     */
    private static void debugLog(Clip clip, int mode, float focusDistance, float blur, int depthTexture, int w, int h, Matrix4f inverse)
    {
        long now = System.currentTimeMillis();

        if (now - debugStamp < 1000L)
        {
            return;
        }

        debugStamp = now;

        float[][] points = {{0.5F, 0.5F}, {0.5F, 0.08F}, {0.5F, 0.92F}, {0.08F, 0.5F}, {0.92F, 0.5F}};
        float[] raw = readDepths(depthTexture, w, h, points);
        StringBuilder samples = new StringBuilder();

        for (int i = 0; i < raw.length; i++)
        {
            samples.append(String.format(" (%.2f,%.2f) raw=%.5f dist=%.2f", points[i][0], points[i][1], raw[i], viewDepth(raw[i], inverse)));
        }

        LOGGER.info("[bbsdof] clip={} mode={} focus={} blur={} {}x{}{}",
            Integer.toHexString(System.identityHashCode(clip)), mode, focusDistance, blur, w, h, samples);
    }

    /** Reads the depth attachment at the given UV points, or -1 when unreadable. */
    private static float[] readDepths(int depthTexture, int w, int h, float[][] points)
    {
        float[] out = new float[points.length];
        int previous = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);

        if (debugFramebuffer <= 0)
        {
            debugFramebuffer = GL30.glGenFramebuffers();
        }

        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, debugFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_READ_FRAMEBUFFER, GL30.GL_DEPTH_ATTACHMENT, GL11.GL_TEXTURE_2D, depthTexture, 0);
        GL11.glReadBuffer(GL11.GL_NONE);

        int status = GL30.glCheckFramebufferStatus(GL30.GL_READ_FRAMEBUFFER);

        if (status == GL30.GL_FRAMEBUFFER_COMPLETE)
        {
            try (MemoryStack stack = MemoryStack.stackPush())
            {
                FloatBuffer buffer = stack.mallocFloat(1);

                for (int i = 0; i < points.length; i++)
                {
                    GL11.glReadPixels((int) (points[i][0] * w), (int) (points[i][1] * h), 1, 1, GL11.GL_DEPTH_COMPONENT, GL11.GL_FLOAT, buffer);

                    out[i] = buffer.get(0);

                    buffer.clear();
                }
            }
        }
        else
        {
            Arrays.fill(out, -1F);

            if (DEBUG)
            {
                LOGGER.info("[bbsdof] depth readback framebuffer incomplete: {}", status);
            }
        }

        GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, previous);

        return out;
    }

    private static float viewDepth(float raw, Matrix4f inverse)
    {
        if (raw < 0F)
        {
            return -1F;
        }

        if (raw >= 0.999999F)
        {
            return 1.0e6F;
        }

        float z = raw * 2F - 1F;
        float nz = inverse.m22() * z + inverse.m32();
        float nw = inverse.m23() * z + inverse.m33();

        return -nz / Math.max(nw, 1.0e-6F);
    }

    private static boolean[] readColorMask()
    {
        try (MemoryStack stack = MemoryStack.stackPush())
        {
            ByteBuffer mask = stack.malloc(4);

            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);

            return new boolean[] {mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0};
        }
    }

    private static void ensure(int w, int h)
    {
        if (framebuffer > 0 && width == w && height == h)
        {
            return;
        }

        delete();

        int previousFramebuffer = GL11.glGetInteger(GL30.GL_FRAMEBUFFER_BINDING);
        int previousTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);

        program = createProgram(GATHER_FRAGMENT_SHADER, "gather");

        if (program <= 0)
        {
            broken = true;

            return;
        }

        guBlurred = GL20.glGetUniformLocation(program, "uBlurred");
        guDepth = GL20.glGetUniformLocation(program, "uDepth");
        guFocusTex = GL20.glGetUniformLocation(program, "uFocusTex");
        guInvProj = GL20.glGetUniformLocation(program, "uInvProj");
        guTexel = GL20.glGetUniformLocation(program, "uTexel");
        guResolution = GL20.glGetUniformLocation(program, "uResolution");
        guBlur = GL20.glGetUniformLocation(program, "uBlur");
        guMaxRadius = GL20.glGetUniformLocation(program, "uMaxRadius");
        guTaps = GL20.glGetUniformLocation(program, "uTaps");
        loadTiltUniforms(program, guTilt);

        compositeProgram = createProgram(COMPOSITE_FRAGMENT_SHADER, "composite");

        if (compositeProgram <= 0)
        {
            broken = true;
            delete();

            return;
        }

        cuColor = GL20.glGetUniformLocation(compositeProgram, "uColor");
        cuDepth = GL20.glGetUniformLocation(compositeProgram, "uDepth");
        cuBokeh = GL20.glGetUniformLocation(compositeProgram, "uBokeh");
        cuFocusTex = GL20.glGetUniformLocation(compositeProgram, "uFocusTex");
        cuInvProj = GL20.glGetUniformLocation(compositeProgram, "uInvProj");
        cuResolution = GL20.glGetUniformLocation(compositeProgram, "uResolution");
        cuBlur = GL20.glGetUniformLocation(compositeProgram, "uBlur");
        cuMaxRadius = GL20.glGetUniformLocation(compositeProgram, "uMaxRadius");
        loadTiltUniforms(compositeProgram, cuTilt);

        dofProgram = createProgram(DOWNSAMPLE_FRAGMENT_SHADER, "downsample");

        if (dofProgram <= 0)
        {
            broken = true;
            delete();

            return;
        }

        duColor = GL20.glGetUniformLocation(dofProgram, "uColor");
        duDepth = GL20.glGetUniformLocation(dofProgram, "uDepth");
        duFocusTex = GL20.glGetUniformLocation(dofProgram, "uFocusTex");
        duInvProj = GL20.glGetUniformLocation(dofProgram, "uInvProj");
        duTexel = GL20.glGetUniformLocation(dofProgram, "uTexel");
        duResolution = GL20.glGetUniformLocation(dofProgram, "uResolution");
        duBlur = GL20.glGetUniformLocation(dofProgram, "uBlur");
        duMaxRadius = GL20.glGetUniformLocation(dofProgram, "uMaxRadius");
        loadTiltUniforms(dofProgram, duTilt);

        vao = GL30.glGenVertexArrays();

        /* Half-resolution colour + radius, with a mip chain the gather samples.
         * The level is clamped explicitly so {@code textureLod} never asks for
         * a level the chain does not have, and capped at the deepest level the
         * gather can actually use so the regeneration every frame stops early
         * instead of shrinking all the way down to one texel. */
        dofWidth = Math.max(1, w / 2);
        dofHeight = Math.max(1, h / 2);
        dofTexture = GL11.glGenTextures();
        GlStateManager._bindTexture(dofTexture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, dofWidth, dofHeight, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR_MIPMAP_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL12.GL_TEXTURE_MAX_LEVEL, Math.min(maxMipLevel(dofWidth, dofHeight), GATHER_MAX_LEVEL));

        dofFramebuffer = GL30.glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, dofFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, dofTexture, 0);

        int dofStatus = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);

        if (dofStatus != GL30.GL_FRAMEBUFFER_COMPLETE)
        {
            LOGGER.error("[bbsdof] Depth of field downsample framebuffer is incomplete: {}", dofStatus);

            broken = true;
            delete();

            return;
        }

        /* Where the gather pass leaves the finished bokeh, still at half
         * resolution; the composite reads it with bilinear filtering. */
        bokehTexture = GL11.glGenTextures();
        GlStateManager._bindTexture(bokehTexture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, dofWidth, dofHeight, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

        gatherFramebuffer = GL30.glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, gatherFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, bokehTexture, 0);

        int gatherStatus = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);

        if (gatherStatus != GL30.GL_FRAMEBUFFER_COMPLETE)
        {
            LOGGER.error("[bbsdof] Depth of field gather framebuffer is incomplete: {}", gatherStatus);

            broken = true;
            delete();

            return;
        }

        colorTexture = GL11.glGenTextures();
        GlStateManager._bindTexture(colorTexture);
        GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGBA8, w, h, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
        GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);

        framebuffer = GL30.glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, framebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, colorTexture, 0);

        int status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);

        /* Destination of the write-back blit. Its colour attachment is swapped
         * for the world framebuffer's texture on every frame. */
        writeFramebuffer = GL30.glGenFramebuffers();

        /* One-pixel ping-pong textures for the focus pass. They are defined
         * with an explicit zero so the first frame has "no previous focus" and
         * snaps instead of easing from nothing. */
        focusProgram = createProgram(FOCUS_FRAGMENT_SHADER, "focus");

        if (focusProgram <= 0)
        {
            broken = true;
            delete();

            return;
        }

        fuDepth = GL20.glGetUniformLocation(focusProgram, "uDepth");
        fuPrev = GL20.glGetUniformLocation(focusProgram, "uPrev");
        fuInvProj = GL20.glGetUniformLocation(focusProgram, "uInvProj");
        fuFocus = GL20.glGetUniformLocation(focusProgram, "uFocus");
        fuMode = GL20.glGetUniformLocation(focusProgram, "uMode");
        fuPoint = GL20.glGetUniformLocation(focusProgram, "uPoint");
        fuSpeed = GL20.glGetUniformLocation(focusProgram, "uSpeed");
        fuDt = GL20.glGetUniformLocation(focusProgram, "uDt");
        fuSnap = GL20.glGetUniformLocation(focusProgram, "uSnap");

        focusFramebuffer = GL30.glGenFramebuffers();

        for (int i = 0; i < 2; i++)
        {
            int texture = GL11.glGenTextures();

            focusTextures[i] = texture;
            GlStateManager._bindTexture(texture);

            try (MemoryStack stack = MemoryStack.stackPush())
            {
                FloatBuffer zero = stack.mallocFloat(1);

                zero.put(0F).flip();
                GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL30.GL_R32F, 1, 1, 0, GL11.GL_RED, GL11.GL_FLOAT, zero);
            }

            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
            GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
        }

        GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, focusFramebuffer);
        GL30.glFramebufferTexture2D(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0, GL11.GL_TEXTURE_2D, focusTextures[0], 0);

        focusRead = 0;
        focusGeneration = -1;
        focusStamp = 0L;

        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFramebuffer);
        GlStateManager._bindTexture(previousTexture);

        if (status != GL30.GL_FRAMEBUFFER_COMPLETE)
        {
            LOGGER.error("[bbsdof] Depth of field framebuffer is incomplete: {}", status);

            broken = true;
            delete();

            return;
        }

        width = w;
        height = h;
    }

    /**
     * Largest mip level the chain of a texture that size actually has. Pinning
     * it on the texture keeps {@code textureLod} inside the valid range without
     * the shader having to know the frame size.
     */
    private static int maxMipLevel(int w, int h)
    {
        int size = Math.min(w, h);

        return size <= 1 ? 0 : 31 - Integer.numberOfLeadingZeros(size);
    }

    private static int createProgram(String fragmentSource, String label)
    {
        int vertex = compile(GL20.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fragment = compile(GL20.GL_FRAGMENT_SHADER, fragmentSource);

        if (vertex <= 0 || fragment <= 0)
        {
            return -1;
        }

        int id = GL20.glCreateProgram();

        GL20.glAttachShader(id, vertex);
        GL20.glAttachShader(id, fragment);
        GL20.glLinkProgram(id);

        GL20.glDeleteShader(vertex);
        GL20.glDeleteShader(fragment);

        if (GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) != GL11.GL_TRUE)
        {
            LOGGER.error("[bbsdof] Failed to link {} program: {}", label, GL20.glGetProgramInfoLog(id));
            GL20.glDeleteProgram(id);

            return -1;
        }

        return id;
    }

    private static int compile(int type, String source)
    {
        int shader = GL20.glCreateShader(type);

        GL20.glShaderSource(shader, source);
        GL20.glCompileShader(shader);

        if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE)
        {
            LOGGER.error("[bbsdof] Failed to compile depth of field shader: {}", GL20.glGetShaderInfoLog(shader));
            GL20.glDeleteShader(shader);

            return -1;
        }

        return shader;
    }

    private static void delete()
    {
        if (program > 0)
        {
            GL20.glDeleteProgram(program);
        }

        if (vao > 0)
        {
            GL30.glDeleteVertexArrays(vao);
        }

        if (colorTexture > 0)
        {
            GL11.glDeleteTextures(colorTexture);
        }

        if (framebuffer > 0)
        {
            GL30.glDeleteFramebuffers(framebuffer);
        }

        if (writeFramebuffer > 0)
        {
            GL30.glDeleteFramebuffers(writeFramebuffer);
        }

        if (dofProgram > 0)
        {
            GL20.glDeleteProgram(dofProgram);
        }

        if (dofTexture > 0)
        {
            GL11.glDeleteTextures(dofTexture);
        }

        if (dofFramebuffer > 0)
        {
            GL30.glDeleteFramebuffers(dofFramebuffer);
        }

        if (compositeProgram > 0)
        {
            GL20.glDeleteProgram(compositeProgram);
        }

        if (bokehTexture > 0)
        {
            GL11.glDeleteTextures(bokehTexture);
        }

        if (gatherFramebuffer > 0)
        {
            GL30.glDeleteFramebuffers(gatherFramebuffer);
        }

        if (focusProgram > 0)
        {
            GL20.glDeleteProgram(focusProgram);
        }

        if (focusFramebuffer > 0)
        {
            GL30.glDeleteFramebuffers(focusFramebuffer);
        }

        for (int i = 0; i < 2; i++)
        {
            if (focusTextures[i] > 0)
            {
                GL11.glDeleteTextures(focusTextures[i]);
                focusTextures[i] = -1;
            }
        }

        program = -1;
        vao = -1;
        colorTexture = -1;
        framebuffer = -1;
        writeFramebuffer = -1;
        dofProgram = -1;
        dofTexture = -1;
        dofFramebuffer = -1;
        dofWidth = -1;
        dofHeight = -1;
        compositeProgram = -1;
        bokehTexture = -1;
        gatherFramebuffer = -1;
        focusProgram = -1;
        focusFramebuffer = -1;
        focusRead = 0;
        focusGeneration = -1;
        focusStamp = 0L;
        width = -1;
        height = -1;
    }
}
