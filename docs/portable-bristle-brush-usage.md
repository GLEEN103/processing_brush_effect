# Portable BristleBrush Usage

`BristleBrush` is a Processing/PApplet-friendly brush class extracted from the
master branch prototype. The host sketch owns the window, background, and final
composition. The brush owns stroke state, internal ink layers, and rendering.

## Mouse Tracking

```java
import org.processing.BristleBrush;
import processing.core.PApplet;

public class Sketch extends PApplet {
    private BristleBrush brush;

    public void settings() {
        size(800, 600, P2D);
        pixelDensity(1);
    }

    public void setup() {
        brush = new BristleBrush(this, width, height);
    }

    public void draw() {
        float now = millis() * 0.001f;

        brush.resize(width, height);
        if (mousePressed) {
            brush.track(mouseX, mouseY, now);
        }
        brush.update(now);

        background(0xffeee8dc);
        brush.render(g);
    }

    public void mousePressed() {
        brush.beginStroke(mouseX, mouseY, millis() * 0.001f);
    }

    public void mouseReleased() {
        brush.endStroke();
    }
}
```

## External Coordinate Tracking

Use this shape when another system continuously feeds coordinates.

```java
brush.beginStroke(x, y, now);
brush.track(nextX, nextY, now + 0.016f);
brush.endStroke();
```

If `track` is called without an active stroke, the brush starts one
automatically.

## Stored Paths

Paths can be sent as a `List<PVector>` or a flat `float[]` containing
`x, y, x, y...`.

```java
brush.drawPath(points, millis() * 0.001f, 1.0f / 60.0f);

float[] coordinates = {
    120.0f, 200.0f,
    180.0f, 230.0f,
    260.0f, 210.0f
};
brush.drawPath(coordinates, millis() * 0.001f, 1.0f / 60.0f);
```

## Public API

- `BristleBrush(PApplet app, int width, int height)`
- `resize(int width, int height)`
- `beginStroke(float x, float y)`
- `beginStroke(float x, float y, float now)`
- `track(float x, float y)`
- `track(float x, float y, float now)`
- `endStroke()`
- `update(float now)`
- `render(PGraphics target)`
- `clear()`
- `isDrawing()`
- `drawPath(List<PVector> points, float startTime, float secondsPerPoint)`
- `drawPath(float[] coordinates, float startTime, float secondsPerPoint)`
- `paintLayer()`
- `activeLayer()`

## Porting Notes

- The class currently lives in package `org.processing`; keep that package or
  update package/import lines when copying it into another project.
- Call `brush.update(now)` once per frame before `brush.render(g)`.
- The brush does not clear the host sketch background.
- The current master-path bristle field does not require shader resources during
  normal use. Keep `/shaders/brush.vert` and `/shaders/brush.frag` on the
  runtime classpath only if you re-enable the legacy shader segment path.
- `render(g)` draws the brush layers at `(0, 0)` using the brush's current layer
  size.
