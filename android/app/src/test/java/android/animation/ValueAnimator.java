package android.animation;

/** El de Android no funciona en las pruebas unitarias. Este dice que las animaciones están quitadas. */
public final class ValueAnimator {
    private ValueAnimator() {}

    public static boolean areAnimatorsEnabled() {
        return false;
    }
}
