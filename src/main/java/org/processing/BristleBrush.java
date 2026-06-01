package org.processing;

import processing.core.PApplet;
import processing.core.PGraphics;
import processing.core.PImage;
import processing.core.PVector;
import processing.opengl.PShader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static processing.core.PApplet.*;
import static processing.core.PConstants.*;


public class BristleBrush {
    private static final float MIN_WIDTH = 18.0f;
    private static final float MAX_WIDTH = 56.0f;
    private static final float MIN_SPACING = 2.0f;
    private static final int MAX_SEGMENTS_PER_FRAME = 96;
    private static final float EDGE_ROUGHNESS = 0.78f;
    private static final float BRISTLE_COUNT = 52.0f;
    private static final boolean DRAW_CPU_FALLBACK = true;
    private static final boolean SINGLE_BRISTLE_PROTOTYPE = true;
    private static final float SEGMENT_OVERLAP_RATIO = 0.18f;
    private static final float START_RAMP_DISTANCE = 180.0f;
    private static final int BRISTLE_INITIAL_CLUSTER_COUNT = 4;
    private static final int BRISTLE_MAX_CLUSTER_COUNT = 14;
    private static final float BRISTLE_ADD_DISTANCE = 42.0f;
    private static final float BRISTLE_TIP_RADIUS = 12.5f;
    private static final float BRISTLE_TUFT_RADIUS = 38.0f;
    private static final float BRISTLE_START_RADIUS_RATIO = 0.2f;
    private static final float BRISTLE_RADIUS_GROWTH_CURVE = 1.35f;
    private static final float BRISTLE_MIN_LIFE = 5.6f;
    private static final float BRISTLE_MAX_LIFE = 11.2f;
    private static final float BRISTLE_MIN_RESPAWN_DISTANCE = 280.0f;
    private static final float BRISTLE_MAX_RESPAWN_DISTANCE = 600.0f;
    private static final float BRISTLE_RADIUS_MIN_SCALE = 0.9f;
    private static final float BRISTLE_RADIUS_MAX_SCALE = 1.55f;
    private static final float BRISTLE_SPEED_LIFE_DRY = 0.0018f;
    private static final float CURVE_SAMPLE_SPACING = 6.0f;
    private static final float BRISTLE_TIME_DRY_RATE = 0.105f;
    private static final float BRISTLE_DISTANCE_DRY_RATE = 0.0009f;
    private static final float RAW_SAMPLE_MIN_DISTANCE = 0.5f;
    private static final float CATMULL_ALPHA = 0.5f;
    private static final float CATMULL_EPSILON = 0.0001f;
    private static final float INK_FIELD_SCALE = 0.5f;
    private static final float INK_FIELD_EROSION_RATE = 38.4f;
    private static final float FRINGE_FIELD_EROSION_RATE = 88.0f;
    private static final float INK_FIELD_DEPOSIT_MARGIN = 2.0f;
    private static final float CLOSED_STROKE_BODY_HALF_WIDTH = BRISTLE_TUFT_RADIUS * 0.72f;
    private static final float FRINGE_RING_THRESHOLD = BRISTLE_TUFT_RADIUS * 0.52f;
    private static final float FRINGE_RADIUS_SCALE = 0.72f;
    private static final float FRINGE_MIN_VISIBLE_RADIUS = 3.2f;
    private static final float FRINGE_MIN_PERSISTENCE_DEPTH = 6.0f;
    private static final float FRINGE_MAX_PERSISTENCE_DEPTH = 28.0f;
    private static final float FRINGE_PERSISTENCE_CURVE = 1.4f;
    private static final float FRINGE_MIN_FORWARD_DOT = -0.15f;
    private static final float FRINGE_FORWARD_OFFSET_SCALE = 0.1f;
    private static final float FRINGE_BACK_OFFSET_SCALE = 0.35f;
    private static final float FRINGE_START_DISTANCE = 32.0f;
    private static final float INK_FIELD_EDGE_AA_WIDTH = 1.35f;
    private static final int INK_COLOR = 0xff0e0c0a;

    private final ArrayList<BrushSegment> pendingSegments = new ArrayList<>();
    private final SplinePoint splineA1 = new SplinePoint();
    private final SplinePoint splineA2 = new SplinePoint();
    private final SplinePoint splineA3 = new SplinePoint();
    private final SplinePoint splineB1 = new SplinePoint();
    private final SplinePoint splineB2 = new SplinePoint();
    private final SplinePoint splineResult = new SplinePoint();

    private PGraphics paintLayer;
    private PGraphics activeLayer;
    private PImage inkFieldImage;
    private float[] inkField;
    private float[] inkCoverageField;
    private float[] fringeField;
    private float[] fringeCoverageField;
    private PShader brushShader;
    private StrokeState stroke;
    private float lastFrameTime;
    private float inkFieldErosion;
    private float fringeFieldErosion;
    private int inkFieldWidth;
    private int inkFieldHeight;
    private int layerWidth;
    private int layerHeight;
    private final PApplet app;

    public BristleBrush(PApplet app, int width, int height) {
        if (app == null) {
            throw new IllegalArgumentException("app must not be null");
        }

        this.app = app;
        createDrawingLayers(width, height);
        lastFrameTime = app.millis() * 0.001f;
    }

    public void resize(int width, int height) {
        resizeDrawingLayersIfNeeded(width, height);
    }

    public void beginStroke(float x, float y) {
        beginStroke(x, y, app.millis() * 0.001f);
    }

    public void beginStroke(float x, float y, float now) {
        stroke = new StrokeState(x, y, now, app.random(1000.0f));
        if (SINGLE_BRISTLE_PROTOTYPE) {
            createBristleCluster(stroke);
        }
    }

    public void track(float x, float y) {
        track(x, y, app.millis() * 0.001f);
    }

    public void track(float x, float y, float now) {
        if (stroke == null) {
            beginStroke(x, y, now);
            return;
        }

        if (SINGLE_BRISTLE_PROTOTYPE) {
            addBristleSample(x, y, now);
        } else {
            addPointerSample(x, y, now);
        }
    }

    public void endStroke() {
        if (SINGLE_BRISTLE_PROTOTYPE && stroke != null) {
            flushBristleSpline();
        }
        stroke = null;
    }

    public boolean isDrawing() {
        return stroke != null;
    }

    public void update(float now) {
        float frameDt = max(0.0f, now - lastFrameTime);
        lastFrameTime = now;

        if (!SINGLE_BRISTLE_PROTOTYPE) {
            flushBrushSegments();
        } else {
            updateAndRenderActiveFootprints(frameDt);
        }
    }

    public void render(PGraphics target) {
        if (target == null) {
            return;
        }

        target.image(paintLayer, 0, 0);
        if (SINGLE_BRISTLE_PROTOTYPE) {
            target.image(activeLayer, 0, 0);
        }
    }

    public void clear() {
        stroke = null;
        pendingSegments.clear();
        createDrawingLayers(layerWidth, layerHeight);
    }

    public PGraphics paintLayer() {
        return paintLayer;
    }

    public PGraphics activeLayer() {
        return activeLayer;
    }

    public void drawPath(List<PVector> points, float startTime, float secondsPerPoint) {
        if (points == null || points.isEmpty()) {
            return;
        }

        float step = max(0.001f, secondsPerPoint);
        PVector first = points.get(0);
        float time = startTime;
        beginStroke(first.x, first.y, time);
        for (int i = 1; i < points.size(); i++) {
            time += step;
            PVector point = points.get(i);
            track(point.x, point.y, time);
        }
        endStroke();
        renderInkFieldsToActiveLayer();
        lastFrameTime = time;
    }

    public void drawPath(float[] coordinates, float startTime, float secondsPerPoint) {
        if (coordinates == null || coordinates.length < 2 || coordinates.length % 2 != 0) {
            return;
        }

        float step = max(0.001f, secondsPerPoint);
        float time = startTime;
        beginStroke(coordinates[0], coordinates[1], time);
        for (int i = 2; i < coordinates.length; i += 2) {
            time += step;
            track(coordinates[i], coordinates[i + 1], time);
        }
        endStroke();
        renderInkFieldsToActiveLayer();
        lastFrameTime = time;
    }

    private void addPointerSample(float x, float y, float now) {
        if (stroke == null) {
            stroke = new StrokeState(x, y, now, app.random(1000.0f));
            return;
        }

        float dx = x - stroke.x;
        float dy = y - stroke.y;
        float distance = sqrt(dx * dx + dy * dy);
        if (distance < 0.01f) {
            return;
        }

        float dt = max(0.001f, now - stroke.time);
        float speed = distance / dt;
        stroke.speed = lerp(stroke.speed, speed, 0.22f);

        float targetPressure = constrain(1.12f - stroke.speed / 1500.0f, 0.18f, 1.0f);
        stroke.pressure = lerp(stroke.pressure, targetPressure, 0.18f);

        float spacing = max(MIN_SPACING, currentWidth() * 0.08f);
        int steps = min(MAX_SEGMENTS_PER_FRAME, max(1, floor(distance / spacing)));
        float prevX = stroke.x;
        float prevY = stroke.y;
        float prevWidth = currentWidth();
        float prevOpacity = currentOpacity();
        float prevDryness = currentDryness();
        float prevDistance = stroke.distance;

        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            float sx = lerp(stroke.x, x, t);
            float sy = lerp(stroke.y, y, t);
            stroke.distance += dist(prevX, prevY, sx, sy);
            stroke.ink = max(0.12f, exp(-stroke.distance / 1450.0f));

            float width = currentWidth();
            float opacity = currentOpacity();
            float dryness = currentDryness();
            pendingSegments.add(new BrushSegment(
                    prevX,
                    prevY,
                    sx,
                    sy,
                    prevWidth,
                    width,
                    (prevOpacity + opacity) * 0.5f,
                    (prevDryness + dryness) * 0.5f,
                    EDGE_ROUGHNESS,
                    BRISTLE_COUNT,
                    prevDistance,
                    stroke.seed + stroke.distance * 0.017f
            ));

            prevX = sx;
            prevY = sy;
            prevWidth = width;
            prevOpacity = opacity;
            prevDryness = dryness;
            prevDistance = stroke.distance;
        }

        stroke.x = x;
        stroke.y = y;
        stroke.time = now;
    }

    private void addBristleSample(float x, float y, float now) {
        if (stroke == null) {
            stroke = new StrokeState(x, y, now, app.random(1000.0f));
            createBristleCluster(stroke);
            return;
        }

        if (stroke.bristles.isEmpty()) {
            createBristleCluster(stroke);
        }

        InputSample lastRawSample = stroke.rawSamples.get(stroke.rawSamples.size() - 1);
        float dx = x - lastRawSample.x;
        float dy = y - lastRawSample.y;
        float distance = sqrt(dx * dx + dy * dy);
        if (distance < RAW_SAMPLE_MIN_DISTANCE) {
            return;
        }

        float dt = max(0.001f, now - stroke.time);
        float speed = distance / dt;
        stroke.speed = lerp(stroke.speed, speed, 0.22f);
        stroke.pressure = lerp(stroke.pressure, constrain(1.12f - stroke.speed / 1500.0f, 0.18f, 1.0f), 0.18f);

        stroke.rawSamples.add(new InputSample(x, y, now));
        processAvailableBristleSplineSpans();

        stroke.x = x;
        stroke.y = y;
        stroke.time = now;
    }

    private void createBristleCluster(StrokeState targetStroke) {
        targetStroke.bristles.clear();
        targetStroke.bristleGeneration = 0;
        targetStroke.nextBristleAddDistance = BRISTLE_ADD_DISTANCE;
        int count = max(1, min(BRISTLE_INITIAL_CLUSTER_COUNT, BRISTLE_MAX_CLUSTER_COUNT));

        for (int i = 0; i < count; i++) {
            addBristle(targetStroke, targetStroke.x, targetStroke.y);
        }
    }

    private void addBristle(StrokeState targetStroke, float x, float y) {
        if (targetStroke.bristles.size() >= BRISTLE_MAX_CLUSTER_COUNT) {
            return;
        }

        float seed = targetStroke.seed + targetStroke.bristleGeneration * 17.31f;
        targetStroke.bristleGeneration++;
        BristleState bristle = new BristleState(x, y, seed);
        initializeBristle(bristle, x, y, seed);
        targetStroke.bristles.add(bristle);
    }

    private void addBristlesForStrokeProgress(float x, float y) {
        while (stroke != null
                && stroke.bristles.size() < BRISTLE_MAX_CLUSTER_COUNT
                && stroke.distance >= stroke.nextBristleAddDistance) {
            addBristle(stroke, x, y);
            stroke.nextBristleAddDistance += BRISTLE_ADD_DISTANCE;
        }
    }

    private void initializeBristle(BristleState bristle, float x, float y, float seed) {
        float angle = stableNoise(seed, 1) * TWO_PI;
        float radius = sqrt(stableNoise(seed, 2)) * BRISTLE_TUFT_RADIUS;
        float radiusScale = lerp(BRISTLE_RADIUS_MIN_SCALE, BRISTLE_RADIUS_MAX_SCALE, pow(stableNoise(seed, 3), 1.35f));
        bristle.x = x;
        bristle.y = y;
        bristle.previousX = x;
        bristle.previousY = y;
        bristle.restOffsetX = cos(angle) * radius;
        bristle.restOffsetY = sin(angle) * radius;
        bristle.baseRadius = BRISTLE_TIP_RADIUS * radiusScale;
        bristle.ink = 1.0f;
        bristle.age = 0.0f;
        bristle.life = lerp(BRISTLE_MIN_LIFE, BRISTLE_MAX_LIFE, stableNoise(seed, 4));
        bristle.respawnDistance = lerp(BRISTLE_MIN_RESPAWN_DISTANCE, BRISTLE_MAX_RESPAWN_DISTANCE, stableNoise(seed, 5));
        bristle.travel = 0.0f;
        bristle.radius = currentBristleRadius(bristle);
        bristle.trailX = 0.0f;
        bristle.trailY = 0.0f;
        bristle.hasTrailPosition = false;
        bristle.fringeTrailX = 0.0f;
        bristle.fringeTrailY = 0.0f;
        bristle.hasFringeTrailPosition = false;
        bristle.generation++;
    }

    private float stableNoise(float seed, int salt) {
        float value = sin(seed * 12.9898f + salt * 78.233f) * 43758.547f;
        return value - floor(value);
    }

    private void flushBristleSpline() {
        if (stroke.rawSamples.isEmpty()) {
            return;
        }

        InputSample lastSample = stroke.rawSamples.get(stroke.rawSamples.size() - 1);
        stroke.rawSamples.add(new InputSample(lastSample.x, lastSample.y, lastSample.time));
        stroke.rawSamples.add(new InputSample(lastSample.x, lastSample.y, lastSample.time));
        processAvailableBristleSplineSpans();
    }

    private void processAvailableBristleSplineSpans() {
        if (stroke == null || stroke.bristles.isEmpty() || stroke.rawSamples.size() < 4) {
            return;
        }

        while (stroke.nextSplineSpan <= stroke.rawSamples.size() - 3) {
            InputSample p0 = stroke.rawSamples.get(stroke.nextSplineSpan - 1);
            InputSample p1 = stroke.rawSamples.get(stroke.nextSplineSpan);
            InputSample p2 = stroke.rawSamples.get(stroke.nextSplineSpan + 1);
            InputSample p3 = stroke.rawSamples.get(stroke.nextSplineSpan + 2);
            emitBristleSplineSpan(p0, p1, p2, p3);
            stroke.nextSplineSpan++;
        }
        pruneProcessedRawSamples();
    }

    private void pruneProcessedRawSamples() {
        int removableCount = stroke.nextSplineSpan - 1;
        if (removableCount < 16) {
            return;
        }

        for (int i = 0; i < removableCount; i++) {
            stroke.rawSamples.remove(0);
        }
        stroke.nextSplineSpan -= removableCount;
    }

    private void emitBristleSplineSpan(InputSample p0, InputSample p1, InputSample p2, InputSample p3) {
        float spanDistance = dist(p1.x, p1.y, p2.x, p2.y);
        if (spanDistance < 0.01f) {
            return;
        }

        float spacing = max(2.0f, CURVE_SAMPLE_SPACING);
        int steps = max(1, min(MAX_SEGMENTS_PER_FRAME, ceil(spanDistance / spacing)));
        float previousX = p1.x;
        float previousY = p1.y;
        float previousTime = p1.time;

        for (int i = 1; i <= steps; i++) {
            float t = i / (float) steps;
            centripetalCatmullRom(p0, p1, p2, p3, t, splineResult);
            float sampleTime = lerp(p1.time, p2.time, t);
            emitBristleClusterSegments(previousX, previousY, splineResult.x, splineResult.y, sampleTime - previousTime);
            stroke.distance += dist(previousX, previousY, splineResult.x, splineResult.y);
            addBristlesForStrokeProgress(splineResult.x, splineResult.y);
            previousX = splineResult.x;
            previousY = splineResult.y;
            previousTime = sampleTime;
        }
    }

    private void emitBristleClusterSegments(
            float previousX,
            float previousY,
            float x,
            float y,
            float dt
    ) {
        float dx = x - previousX;
        float dy = y - previousY;
        float length = max(0.001f, sqrt(dx * dx + dy * dy));
        float tx = dx / length;
        float ty = dy / length;
        float nx = -ty;
        float ny = tx;

        float speed = length / max(0.001f, dt);
        depositClosedStrokeEnvelope(previousX, previousY, x, y, currentClosedStrokeHalfWidth());

        for (BristleState bristle : stroke.bristles) {
            float fringeOffsetY = fringeLongitudinalOffset(bristle.restOffsetY);
            float ax = previousX + nx * bristle.restOffsetX + tx * bristle.restOffsetY;
            float ay = previousY + ny * bristle.restOffsetX + ty * bristle.restOffsetY;
            float bx = x + nx * bristle.restOffsetX + tx * bristle.restOffsetY;
            float by = y + ny * bristle.restOffsetX + ty * bristle.restOffsetY;
            float fringeAx = previousX + nx * bristle.restOffsetX + tx * fringeOffsetY;
            float fringeAy = previousY + ny * bristle.restOffsetX + ty * fringeOffsetY;
            float fringeBx = x + nx * bristle.restOffsetX + tx * fringeOffsetY;
            float fringeBy = y + ny * bristle.restOffsetX + ty * fringeOffsetY;

            if (bristle.hasTrailPosition) {
                ax = bristle.trailX;
                ay = bristle.trailY;
            } else {
                bristle.hasTrailPosition = true;
            }

            boolean hasExistingFringeTrail = bristle.hasFringeTrailPosition;
            if (hasExistingFringeTrail) {
                fringeAx = bristle.fringeTrailX;
                fringeAy = bristle.fringeTrailY;
            } else {
                bristle.hasFringeTrailPosition = true;
            }

            float distance = dist(ax, ay, bx, by);
            float segmentEndDistance = stroke.distance + length;
            updateBristle(bristle, bx, by, dt, distance, speed);
            if (hasExistingFringeTrail
                    && shouldDepositFringe(bristle)
                    && isForwardFringeSegment(fringeAx, fringeAy, fringeBx, fringeBy, tx, ty)) {
                depositBristleFringe(bristle, fringeAx, fringeAy, fringeBx, fringeBy, segmentEndDistance);
            }
            bristle.trailX = bx;
            bristle.trailY = by;
            bristle.fringeTrailX = fringeBx;
            bristle.fringeTrailY = fringeBy;
        }
    }

    private void centripetalCatmullRom(
            InputSample p0,
            InputSample p1,
            InputSample p2,
            InputSample p3,
            float u,
            SplinePoint result
    ) {
        float t0 = 0.0f;
        float t1 = catmullKnot(t0, p0, p1);
        float t2 = catmullKnot(t1, p1, p2);
        float t3 = catmullKnot(t2, p2, p3);
        float t = lerp(t1, t2, constrain(u, 0.0f, 1.0f));

        interpolatePoint(p0.x, p0.y, t0, p1.x, p1.y, t1, t, splineA1);
        interpolatePoint(p1.x, p1.y, t1, p2.x, p2.y, t2, t, splineA2);
        interpolatePoint(p2.x, p2.y, t2, p3.x, p3.y, t3, t, splineA3);
        interpolatePoint(splineA1.x, splineA1.y, t0, splineA2.x, splineA2.y, t2, t, splineB1);
        interpolatePoint(splineA2.x, splineA2.y, t1, splineA3.x, splineA3.y, t3, t, splineB2);
        interpolatePoint(splineB1.x, splineB1.y, t1, splineB2.x, splineB2.y, t2, t, result);
    }

    private float catmullKnot(float previousT, InputSample a, InputSample b) {
        float distance = max(CATMULL_EPSILON, dist(a.x, a.y, b.x, b.y));
        return previousT + pow(distance, CATMULL_ALPHA);
    }

    private void interpolatePoint(
            float ax,
            float ay,
            float at,
            float bx,
            float by,
            float bt,
            float t,
            SplinePoint result
    ) {
        float denominator = max(CATMULL_EPSILON, bt - at);
        float wa = (bt - t) / denominator;
        float wb = (t - at) / denominator;
        result.x = ax * wa + bx * wb;
        result.y = ay * wa + by * wb;
    }

    private void updateBristle(BristleState bristle, float x, float y, float dt, float distance, float speed) {
        bristle.previousX = bristle.x;
        bristle.previousY = bristle.y;
        bristle.x = x;
        bristle.y = y;
        float speedLifeScale = constrain(speed / 1800.0f, 0.35f, 1.65f);
        bristle.age += max(0.0f, dt) * speedLifeScale + distance * BRISTLE_SPEED_LIFE_DRY;
        bristle.travel += distance;

        float depletion = max(0.0f, dt) * bristle.dryRate + distance * bristle.distanceDryRate;
        bristle.ink = max(0.0f, bristle.ink - depletion);
        bristle.radius = currentBristleRadius(bristle);
    }

    private float currentBristleRadius(BristleState bristle) {
        float progress = bristleLifeProgress(bristle);
        float growth = 1.0f - pow(1.0f - progress, BRISTLE_RADIUS_GROWTH_CURVE);
        float startRadius = bristle.baseRadius * BRISTLE_START_RADIUS_RATIO;
        return startRadius + (bristle.baseRadius - startRadius) * growth;
    }

    private float bristleLifeProgress(BristleState bristle) {
        float ageT = bristle.life <= 0.0f ? 1.0f : bristle.age / bristle.life;
        float travelT = bristle.respawnDistance <= 0.0f ? 1.0f : bristle.travel / bristle.respawnDistance;
        return constrain(max(ageT, travelT), 0.0f, 1.0f);
    }

    private float currentClosedStrokeHalfWidth() {
        return CLOSED_STROKE_BODY_HALF_WIDTH;
    }

    private void depositClosedStrokeEnvelope(float ax, float ay, float bx, float by, float halfWidth) {
        if (dist(ax, ay, bx, by) < 0.01f) {
            return;
        }

        depositCapsuleToField(inkField, inkCoverageField, inkFieldErosion, ax, ay, bx, by, max(0.5f, halfWidth), 0.0f);
    }

    private boolean shouldDepositFringe(BristleState bristle) {
        float fringeOffsetY = fringeLongitudinalOffset(bristle.restOffsetY);
        float offsetRadius = sqrt(bristle.restOffsetX * bristle.restOffsetX + fringeOffsetY * fringeOffsetY);
        return offsetRadius >= FRINGE_RING_THRESHOLD;
    }

    private float fringeLongitudinalOffset(float restOffsetY) {
        float scale = restOffsetY > 0.0f ? FRINGE_FORWARD_OFFSET_SCALE : FRINGE_BACK_OFFSET_SCALE;
        return restOffsetY * scale;
    }

    private boolean isForwardFringeSegment(float ax, float ay, float bx, float by, float tx, float ty) {
        float dx = bx - ax;
        float dy = by - ay;
        float length = sqrt(dx * dx + dy * dy);
        if (length < 0.001f) {
            return false;
        }

        float forward = (dx * tx + dy * ty) / length;
        return forward >= FRINGE_MIN_FORWARD_DOT;
    }

    private void depositBristleFringe(BristleState bristle, float ax, float ay, float bx, float by, float segmentEndDistance) {
        if (dist(ax, ay, bx, by) < 0.01f) {
            return;
        }

        float startRamp = fringeStartRamp(segmentEndDistance);
        if (startRamp <= 0.0f) {
            return;
        }

        float radius = max(FRINGE_MIN_VISIBLE_RADIUS, bristle.radius * FRINGE_RADIUS_SCALE);
        depositCapsuleToField(
                fringeField,
                fringeCoverageField,
                fringeFieldErosion,
                ax,
                ay,
                bx,
                by,
                radius,
                fringePersistenceDepth(bristle) * startRamp
        );
    }

    private float fringePersistenceDepth(BristleState bristle) {
        float maxRadius = BRISTLE_TIP_RADIUS * BRISTLE_RADIUS_MAX_SCALE;
        float radiusT = constrain(bristle.radius / max(0.001f, maxRadius), 0.0f, 1.0f);
        float thinness = 1.0f - radiusT;
        return lerp(FRINGE_MIN_PERSISTENCE_DEPTH, FRINGE_MAX_PERSISTENCE_DEPTH, pow(thinness, FRINGE_PERSISTENCE_CURVE));
    }

    private float fringeStartRamp(float distance) {
        float t = constrain(distance / max(0.001f, FRINGE_START_DISTANCE), 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private void updateAndRenderActiveFootprints(float dt) {
        float safeDt = max(0.0f, dt);
        inkFieldErosion += INK_FIELD_EROSION_RATE * INK_FIELD_SCALE * safeDt;
        fringeFieldErosion += FRINGE_FIELD_EROSION_RATE * INK_FIELD_SCALE * safeDt;
        renderInkFieldsToActiveLayer();
    }

    private void depositCapsuleToField(
            float[] field,
            float[] coverageField,
            float erosion,
            float ax,
            float ay,
            float bx,
            float by,
            float radius,
            float persistenceDepth
    ) {
        if (field == null || coverageField == null || inkFieldWidth <= 0 || inkFieldHeight <= 0) {
            return;
        }

        float scale = INK_FIELD_SCALE;
        float fax = ax * scale;
        float fay = ay * scale;
        float fbx = bx * scale;
        float fby = by * scale;
        float fieldRadius = max(0.5f, radius * scale);
        float pad = fieldRadius + INK_FIELD_DEPOSIT_MARGIN;
        int minX = constrain(floor(min(fax, fbx) - pad), 0, inkFieldWidth - 1);
        int maxX = constrain(ceil(max(fax, fbx) + pad), 0, inkFieldWidth - 1);
        int minY = constrain(floor(min(fay, fby) - pad), 0, inkFieldHeight - 1);
        int maxY = constrain(ceil(max(fay, fby) + pad), 0, inkFieldHeight - 1);

        float dx = fbx - fax;
        float dy = fby - fay;
        float lengthSq = max(0.0001f, dx * dx + dy * dy);

        for (int y = minY; y <= maxY; y++) {
            float py = y + 0.5f;
            int row = y * inkFieldWidth;
            for (int x = minX; x <= maxX; x++) {
                float px = x + 0.5f;
                float segmentT = constrain(((px - fax) * dx + (py - fay) * dy) / lengthSq, 0.0f, 1.0f);
                float cx = fax + dx * segmentT;
                float cy = fay + dy * segmentT;
                float signedCoverage = fieldRadius - dist(px, py, cx, cy);
                if (signedCoverage <= 0.0f) {
                    continue;
                }

                int index = row + x;
                field[index] = max(field[index], erosion + signedCoverage + persistenceDepth);
                coverageField[index] = max(coverageField[index], signedCoverage);
            }
        }
    }

    private void renderInkFieldsToActiveLayer() {
        if (inkField == null
                || inkCoverageField == null
                || fringeField == null
                || fringeCoverageField == null
                || inkFieldImage == null) {
            return;
        }

        inkFieldImage.loadPixels();
        for (int i = 0; i < inkField.length; i++) {
            float bodyRemaining = inkField[i] - inkFieldErosion;
            float fringeRemaining = fringeField[i] - fringeFieldErosion;
            boolean bodyVisible = bodyRemaining > 0.0f;
            boolean fringeVisible = fringeRemaining > 0.0f;

            if (!bodyVisible) {
                inkField[i] = 0.0f;
                inkCoverageField[i] = 0.0f;
            }
            if (!fringeVisible) {
                fringeField[i] = 0.0f;
                fringeCoverageField[i] = 0.0f;
            }

            float bodyAlpha = bodyVisible ? fieldEdgeAlpha(bodyRemaining, inkCoverageField[i]) : 0.0f;
            float fringeAlpha = fringeVisible ? fieldEdgeAlpha(fringeRemaining, fringeCoverageField[i]) : 0.0f;
            float alpha = max(bodyAlpha, fringeAlpha);
            if (alpha > 0.0f) {
                inkFieldImage.pixels[i] = colorWithAlpha(INK_COLOR, round(alpha * 255.0f));
            } else {
                inkFieldImage.pixels[i] = 0x00000000;
            }
        }
        inkFieldImage.updatePixels();

        activeLayer.beginDraw();
        activeLayer.clear();
        activeLayer.resetShader();
        activeLayer.smooth(4);
        activeLayer.image(inkFieldImage, 0, 0, layerWidth, layerHeight);
        activeLayer.endDraw();
    }

    private float fieldEdgeAlpha(float remainingDepth, float coverageDepth) {
        float edgeDepth = min(max(0.0f, remainingDepth), max(0.0f, coverageDepth));
        float t = constrain(edgeDepth / INK_FIELD_EDGE_AA_WIDTH, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private int colorWithAlpha(int color, int alpha) {
        int clampedAlpha = constrain(alpha, 0, 255);
        return (clampedAlpha << 24) | (color & 0x00ffffff);
    }

    private void createDrawingLayers(int targetWidth, int targetHeight) {
        layerWidth = max(1, targetWidth);
        layerHeight = max(1, targetHeight);

        paintLayer = app.createGraphics(layerWidth, layerHeight, P2D);
        paintLayer.beginDraw();
        paintLayer.clear();
        paintLayer.endDraw();

        activeLayer = app.createGraphics(layerWidth, layerHeight, P2D);
        activeLayer.beginDraw();
        activeLayer.clear();
        activeLayer.smooth(4);
        activeLayer.endDraw();

        createInkField(layerWidth, layerHeight);
    }

    private void resizeDrawingLayersIfNeeded(int targetWidth, int targetHeight) {
        if (targetWidth == layerWidth && targetHeight == layerHeight) {
            return;
        }

        PGraphics previousPaintLayer = paintLayer;
        float[] previousInkField = inkField;
        float[] previousInkCoverageField = inkCoverageField;
        float[] previousFringeField = fringeField;
        float[] previousFringeCoverageField = fringeCoverageField;
        int previousInkFieldWidth = inkFieldWidth;
        int previousInkFieldHeight = inkFieldHeight;
        float previousInkFieldErosion = inkFieldErosion;
        float previousFringeFieldErosion = fringeFieldErosion;
        int previousWidth = layerWidth;
        int previousHeight = layerHeight;

        createDrawingLayers(targetWidth, targetHeight);

        if (previousPaintLayer != null) {
            paintLayer.beginDraw();
            paintLayer.image(previousPaintLayer, 0, 0, previousWidth, previousHeight);
            paintLayer.endDraw();
        }

        restoreInkField(previousInkField, previousInkFieldWidth, previousInkFieldHeight, previousInkFieldErosion);
        restoreInkCoverageField(previousInkCoverageField, previousInkFieldWidth, previousInkFieldHeight);
        restoreFringeField(previousFringeField, previousInkFieldWidth, previousInkFieldHeight, previousFringeFieldErosion);
        restoreFringeCoverageField(previousFringeCoverageField, previousInkFieldWidth, previousInkFieldHeight);
    }

    private void createInkField(int targetWidth, int targetHeight) {
        inkFieldWidth = max(1, ceil(targetWidth * INK_FIELD_SCALE));
        inkFieldHeight = max(1, ceil(targetHeight * INK_FIELD_SCALE));
        inkField = new float[inkFieldWidth * inkFieldHeight];
        inkCoverageField = new float[inkFieldWidth * inkFieldHeight];
        fringeField = new float[inkFieldWidth * inkFieldHeight];
        fringeCoverageField = new float[inkFieldWidth * inkFieldHeight];
        inkFieldImage = app.createImage(inkFieldWidth, inkFieldHeight, ARGB);
        inkFieldErosion = 0.0f;
        fringeFieldErosion = 0.0f;
    }

    private void restoreInkField(
            float[] previousInkField,
            int previousInkFieldWidth,
            int previousInkFieldHeight,
            float previousInkFieldErosion
    ) {
        if (previousInkField == null || inkField == null) {
            return;
        }

        restoreField(previousInkField, previousInkFieldWidth, previousInkFieldHeight, inkField);
        inkFieldErosion = previousInkFieldErosion;
    }

    private void restoreInkCoverageField(
            float[] previousInkCoverageField,
            int previousInkFieldWidth,
            int previousInkFieldHeight
    ) {
        if (previousInkCoverageField == null || inkCoverageField == null) {
            return;
        }

        restoreField(previousInkCoverageField, previousInkFieldWidth, previousInkFieldHeight, inkCoverageField);
    }

    private void restoreFringeField(
            float[] previousFringeField,
            int previousInkFieldWidth,
            int previousInkFieldHeight,
            float previousFringeFieldErosion
    ) {
        if (previousFringeField == null || fringeField == null) {
            return;
        }

        restoreField(previousFringeField, previousInkFieldWidth, previousInkFieldHeight, fringeField);
        fringeFieldErosion = previousFringeFieldErosion;
    }

    private void restoreFringeCoverageField(
            float[] previousFringeCoverageField,
            int previousInkFieldWidth,
            int previousInkFieldHeight
    ) {
        if (previousFringeCoverageField == null || fringeCoverageField == null) {
            return;
        }

        restoreField(previousFringeCoverageField, previousInkFieldWidth, previousInkFieldHeight, fringeCoverageField);
    }

    private void restoreField(float[] previousField, int previousInkFieldWidth, int previousInkFieldHeight, float[] targetField) {
        int copyWidth = min(previousInkFieldWidth, inkFieldWidth);
        int copyHeight = min(previousInkFieldHeight, inkFieldHeight);
        for (int y = 0; y < copyHeight; y++) {
            int previousRow = y * previousInkFieldWidth;
            int row = y * inkFieldWidth;
            for (int x = 0; x < copyWidth; x++) {
                targetField[row + x] = previousField[previousRow + x];
            }
        }
    }

    private float currentWidth() {
        float inkTaper = lerp(0.55f, 1.0f, stroke.ink);
        float speedSpread = constrain(1.05f - stroke.speed / 3200.0f, 0.78f, 1.0f);
        float startRamp = strokeStartRamp();
        return lerp(MIN_WIDTH * 0.48f, lerp(MIN_WIDTH, MAX_WIDTH, stroke.pressure), startRamp)
                * inkTaper
                * speedSpread;
    }

    private float currentOpacity() {
        float speedFade = constrain(1.08f - stroke.speed / 1900.0f, 0.22f, 1.0f);
        float startRamp = strokeStartRamp();
        return 0.62f * stroke.pressure * stroke.ink * speedFade * lerp(0.08f, 1.0f, startRamp);
    }

    private float currentDryness() {
        float speedDry = constrain(stroke.speed / 1800.0f, 0.0f, 1.0f);
        float inkDry = 1.0f - stroke.ink;
        float startRamp = strokeStartRamp();
        return constrain(0.42f + speedDry * 0.28f + inkDry * 0.38f + (1.0f - startRamp) * 0.22f, 0.0f, 0.97f);
    }

    private float strokeStartRamp() {
        float t = constrain(stroke.distance / START_RAMP_DISTANCE, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private void enqueueDab(float x, float y) {
        float width = currentWidth();
        pendingSegments.add(new BrushSegment(
                x,
                y,
                x + 0.01f,
                y,
                width,
                width,
                currentOpacity(),
                currentDryness(),
                EDGE_ROUGHNESS,
                BRISTLE_COUNT,
                stroke.distance,
                stroke.seed + stroke.distance * 0.017f
        ));
    }

    private void flushBrushSegments() {
        if (pendingSegments.isEmpty()) {
            return;
        }

        paintLayer.beginDraw();
        paintLayer.noStroke();
        paintLayer.fill(255);

        for (BrushSegment segment : pendingSegments) {
            if (DRAW_CPU_FALLBACK) {
                drawBaseInkSegment(segment);
            }

            ExtendedSegment extended = extendSegment(segment);
            PShader shader = brushShader();
            shader.set("uResolution", (float) layerWidth, (float) layerHeight);
            shader.set("uColor", 0.055f, 0.047f, 0.038f, 1.0f);
            shader.set("uA", extended.ax, extended.ay);
            shader.set("uB", extended.bx, extended.by);
            shader.set("uWidthA", segment.widthA);
            shader.set("uWidthB", segment.widthB);
            shader.set("uOpacity", segment.opacity);
            shader.set("uDryness", segment.dryness);
            shader.set("uEdgeRoughness", segment.edgeRoughness);
            shader.set("uBristleCount", segment.bristleCount);
            shader.set("uStrokeDistance", segment.strokeDistance);
            shader.set("uSeed", segment.seed);
            paintLayer.shader(shader);

            float pad = max(segment.widthA, segment.widthB) * 1.55f + 5.0f;
            float left = min(extended.ax, extended.bx) - pad;
            float top = min(extended.ay, extended.by) - pad;
            float right = max(extended.ax, extended.bx) + pad;
            float bottom = max(extended.ay, extended.by) + pad;
            paintLayer.rect(left, top, right - left, bottom - top);
            paintLayer.resetShader();
        }
        paintLayer.endDraw();
        pendingSegments.clear();
    }

    private void drawBaseInkSegment(BrushSegment segment) {
        ExtendedSegment extended = extendSegment(segment);
        float dx = extended.bx - extended.ax;
        float dy = extended.by - extended.ay;
        float len = max(0.001f, sqrt(dx * dx + dy * dy));
        float nx = -dy / len;
        float ny = dx / len;
        float w0 = segment.widthA;
        float w1 = segment.widthB;

        paintLayer.resetShader();
        paintLayer.noStroke();
        paintLayer.fill(14, 12, 10, constrain(segment.opacity * 34.0f, 4.0f, 18.0f));
        paintLayer.quad(
                extended.ax + nx * w0, extended.ay + ny * w0,
                extended.bx + nx * w1, extended.by + ny * w1,
                extended.bx - nx * w1, extended.by - ny * w1,
                extended.ax - nx * w0, extended.ay - ny * w0
        );
        paintLayer.fill(255);
    }

    private ExtendedSegment extendSegment(BrushSegment segment) {
        float dx = segment.bx - segment.ax;
        float dy = segment.by - segment.ay;
        float len = max(0.001f, sqrt(dx * dx + dy * dy));
        float tx = dx / len;
        float ty = dy / len;
        float overlap = max(2.0f, max(segment.widthA, segment.widthB) * SEGMENT_OVERLAP_RATIO);
        return new ExtendedSegment(
                segment.ax - tx * overlap,
                segment.ay - ty * overlap,
                segment.bx + tx * overlap,
                segment.by + ty * overlap
        );
    }

    private PShader brushShader() {
        if (brushShader == null) {
            brushShader = new PShader(
                    app,
                    readResourceLines("/shaders/brush.vert"),
                    readResourceLines("/shaders/brush.frag")
            );
        }
        return brushShader;
    }

    private String[] readResourceLines(String path) {
        try (InputStream input = BristleBrush.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("Missing shader resource: " + path);
            }

            ArrayList<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            return lines.toArray(new String[0]);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read shader resource: " + path, exception);
        }
    }

    private static class StrokeState {
        float x;
        float y;
        float time;
        float speed;
        float pressure = 0.75f;
        float distance;
        float ink = 1.0f;
        final ArrayList<BristleState> bristles = new ArrayList<>();
        final ArrayList<InputSample> rawSamples = new ArrayList<>();
        int nextSplineSpan = 1;
        int bristleGeneration;
        float nextBristleAddDistance = BRISTLE_ADD_DISTANCE;
        final float seed;

        StrokeState(float x, float y, float time, float seed) {
            this.x = x;
            this.y = y;
            this.time = time;
            this.seed = seed;
            rawSamples.add(new InputSample(x, y, time));
            rawSamples.add(new InputSample(x, y, time));
        }
    }

    private static class InputSample {
        final float x;
        final float y;
        final float time;

        InputSample(float x, float y, float time) {
            this.x = x;
            this.y = y;
            this.time = time;
        }
    }

    private static class SplinePoint {
        float x;
        float y;

        SplinePoint() {
        }

        SplinePoint(float x, float y) {
            this.x = x;
            this.y = y;
        }
    }

    private static class BristleState {
        float x;
        float y;
        float previousX;
        float previousY;
        float restOffsetX;
        float restOffsetY;
        float baseRadius;
        float radius;
        float ink = 1.0f;
        final float dryRate;
        final float distanceDryRate;
        float age;
        float life = 1.0f;
        float respawnDistance = BRISTLE_MAX_RESPAWN_DISTANCE;
        float travel;
        float trailX;
        float trailY;
        boolean hasTrailPosition;
        float fringeTrailX;
        float fringeTrailY;
        boolean hasFringeTrailPosition;
        final float seed;
        int generation;

        BristleState(float x, float y, float seed) {
            this.x = x;
            this.y = y;
            this.previousX = x;
            this.previousY = y;
            this.baseRadius = BRISTLE_TIP_RADIUS;
            this.radius = BRISTLE_TIP_RADIUS;
            this.dryRate = BRISTLE_TIME_DRY_RATE;
            this.distanceDryRate = BRISTLE_DISTANCE_DRY_RATE;
            this.seed = seed;
        }
    }

    private static class BrushSegment {
        final float ax;
        final float ay;
        final float bx;
        final float by;
        final float widthA;
        final float widthB;
        final float opacity;
        final float dryness;
        final float edgeRoughness;
        final float bristleCount;
        final float strokeDistance;
        final float seed;

        BrushSegment(
                float ax,
                float ay,
                float bx,
                float by,
                float widthA,
                float widthB,
                float opacity,
                float dryness,
                float edgeRoughness,
                float bristleCount,
                float strokeDistance,
                float seed
        ) {
            this.ax = ax;
            this.ay = ay;
            this.bx = bx;
            this.by = by;
            this.widthA = widthA;
            this.widthB = widthB;
            this.opacity = opacity;
            this.dryness = dryness;
            this.edgeRoughness = edgeRoughness;
            this.bristleCount = bristleCount;
            this.strokeDistance = strokeDistance;
            this.seed = seed;
        }
    }

    private static class ExtendedSegment {
        final float ax;
        final float ay;
        final float bx;
        final float by;

        ExtendedSegment(float ax, float ay, float bx, float by) {
            this.ax = ax;
            this.ay = ay;
            this.bx = bx;
            this.by = by;
        }
    }
}
