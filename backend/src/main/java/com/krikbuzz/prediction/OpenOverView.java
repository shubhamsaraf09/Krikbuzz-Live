package com.krikbuzz.prediction;

/** The next over that can be predicted. open is false when no over is open. */
public record OpenOverView(int innings, int over, boolean open) {
}
