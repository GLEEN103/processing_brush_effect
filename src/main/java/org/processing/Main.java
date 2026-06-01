package org.processing;

import processing.core.PApplet;

public class Main extends PApplet {
    private static final int PAPER_COLOR = 0xffeee8dc;
    private static final float CURSOR_RADIUS = 50.5f;

    private BristleBrush brush;

    public static void main(String[] args) {
        PApplet.main(Main.class.getName());
    }

    @Override
    public void settings() {
        size(800, 600, P2D);
        pixelDensity(1);
    }

    @Override
    public void setup() {
        surface.setTitle("Portable Bristle Brush Demo");
        surface.setResizable(true);
        smooth(8);
        noStroke();
        brush = new BristleBrush(this, width, height);
    }

    @Override
    public void draw() {
        float now = millis() * 0.001f;

        brush.resize(width, height);
        if (mousePressed) {
            brush.track(mouseX, mouseY, now);
        }
        brush.update(now);

        background(PAPER_COLOR);
        brush.render(g);
        drawCursorPreview();
    }

    @Override
    public void mousePressed() {
        brush.beginStroke(mouseX, mouseY, millis() * 0.001f);
    }

    @Override
    public void mouseReleased() {
        brush.endStroke();
    }

    private void drawCursorPreview() {
        if (!mousePressed) {
            return;
        }

        noFill();
        strokeWeight(1.0f);
        stroke(20, 18, 14, 80);
        ellipse(mouseX, mouseY, CURSOR_RADIUS * 2.0f, CURSOR_RADIUS * 2.0f);
        noStroke();
    }
}
