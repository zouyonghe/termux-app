package com.termux.terminal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable animation state carried with an image snapshot. */
public final class KittyGraphicsAnimation {

    public enum State { STOPPED, PLAYING }

    public static final class Frame {
        private final int number;
        private final int baseFrameNumber;
        private final int x;
        private final int y;
        private final KittyGraphicsImage image;

        Frame(int number, int baseFrameNumber, int x, int y, KittyGraphicsImage image) {
            this.number = number;
            this.baseFrameNumber = baseFrameNumber;
            this.x = x;
            this.y = y;
            this.image = image;
        }

        public int getNumber() { return number; }
        public int getBaseFrameNumber() { return baseFrameNumber; }
        public int getX() { return x; }
        public int getY() { return y; }
        public int getWidth() { return image.getWidth(); }
        public int getHeight() { return image.getHeight(); }
        public KittyGraphicsImage getImage() { return image; }
    }

    private final List<Frame> frames;
    private final int currentFrameNumber;
    private final State state;
    private final int loopCount;
    private final int completedLoops;
    private final long frameStartedAt;

    KittyGraphicsAnimation() {
        this(Collections.<Frame>emptyList(), 0, State.STOPPED, 0, 0, 0);
    }

    static KittyGraphicsAnimation root(KittyGraphicsImage image) {
        List<Frame> frames = new ArrayList<>();
        frames.add(new Frame(1, 0, 0, 0, image));
        return new KittyGraphicsAnimation(frames, 1, State.STOPPED, 0, 0, 0);
    }

    private KittyGraphicsAnimation(List<Frame> frames, int currentFrameNumber, State state, int loopCount,
                                   int completedLoops, long frameStartedAt) {
        this.frames = Collections.unmodifiableList(new ArrayList<>(frames));
        this.currentFrameNumber = currentFrameNumber;
        this.state = state;
        this.loopCount = loopCount;
        this.completedLoops = completedLoops;
        this.frameStartedAt = frameStartedAt;
    }

    public List<Frame> getFrames() { return frames; }
    public int getCurrentFrameNumber() { return currentFrameNumber; }
    public State getState() { return state; }
    public boolean isPlaying() { return state == State.PLAYING && !frames.isEmpty(); }

    KittyGraphicsAnimation withFrame(Frame frame) {
        List<Frame> updated = new ArrayList<>(frames);
        for (int i = 0; i < updated.size(); i++) {
            if (updated.get(i).number == frame.number) {
                updated.set(i, frame);
                return new KittyGraphicsAnimation(updated, currentFrameNumber == 0 ? frame.number : currentFrameNumber,
                        state, loopCount, completedLoops, frameStartedAt);
            }
        }
        updated.add(frame);
        return new KittyGraphicsAnimation(updated, currentFrameNumber == 0 ? frame.number : currentFrameNumber,
                state, loopCount, completedLoops, frameStartedAt);
    }

    KittyGraphicsAnimation withoutFrames() {
        return new KittyGraphicsAnimation();
    }

    KittyGraphicsAnimation control(int selectedFrameNumber, int stateValue, int requestedLoopCount, long now) {
        int selected = selectedFrameNumber == 0 ? currentFrameNumber : selectedFrameNumber;
        if (selected != 0 && frame(selected) == null) throw new IllegalArgumentException("Unknown kitty graphics animation frame");
        State requestedState = stateValue >= 2 ? State.PLAYING : stateValue == 1 ? State.STOPPED : state;
        int loops = requestedLoopCount == 0 ? loopCount : requestedLoopCount;
        return new KittyGraphicsAnimation(frames, selected, requestedState, loops, 0, now);
    }

    KittyGraphicsAnimation advance(long now) {
        if (!isPlaying() || now - frameStartedAt < 100) return this;
        int index = frameIndex(currentFrameNumber);
        int nextIndex = index + 1;
        int loops = completedLoops;
        State nextState = state;
        if (nextIndex >= frames.size()) {
            nextIndex = 0;
            loops++;
            if (loopCount != 0 && loops >= loopCount) {
                nextIndex = frames.size() - 1;
                nextState = State.STOPPED;
            }
        }
        return new KittyGraphicsAnimation(frames, frames.get(nextIndex).number, nextState, loopCount, loops, now);
    }

    Frame getCurrentFrame() { return frame(currentFrameNumber); }

    private Frame frame(int number) {
        for (Frame frame : frames) if (frame.number == number) return frame;
        return null;
    }

    private int frameIndex(int number) {
        for (int i = 0; i < frames.size(); i++) if (frames.get(i).number == number) return i;
        return 0;
    }
}
