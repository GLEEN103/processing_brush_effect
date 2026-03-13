package org.processing;

import processing.core.PApplet;
import processing.sound.SoundFile;


public class Main extends PApplet {
    public static void main(String[] args) {
        PApplet.main(Main.class.getName());
    }

    @Override
    public void settings() {
        size(800, 600);
    }

    @Override
    public void setup() {
        SoundFile bgm = new SoundFile(this, "Swing Out of Time_v08.wav");
        bgm.play();
        background(30);
        noStroke();
    }

    @Override
    public void draw() {
        fill(255);
        ellipse(mouseX, mouseY, 100, 100);
    }
}
