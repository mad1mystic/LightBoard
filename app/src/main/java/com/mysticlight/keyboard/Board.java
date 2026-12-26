package com.mysticlight.keyboard;

import android.view.View;

interface Board {

    int MENU_ONEHAND = 1, MENU_SPLIT = 2, MENU_CLIP = 3, MENU_COPY = 4, MENU_SELECT = 5, MENU_FLOAT = 6, MENU_UNDO = 7, MENU_REDO = 8, MENU_SELECT_ALL = 9;

    View view();
    void setListener(KeyboardView.Listener l);
    void setSwipe(SwipeDecoder s);
    void setSwipeEnabled(boolean on);
    void setHaptic(boolean on);
    void setLayout(Layouts.L lay);
    void setPage(int p);
    int getPage();
    void setShift(int s);
    void setSuggestions(String a, String b, String c);
    void setClip(String s);
    void setUndo(String label, boolean redo);
    void setMenuSwap(boolean on);
    void setClipImage(android.graphics.Bitmap b);
    void setEnterLabel(String s);
    void setNumRow(boolean v);
    void setGlobeMode(boolean g);
    void setCommaKey(boolean on);
    void setShowWords(boolean v);
    void setHeightScale(float s);

    /** Board height in pixels at a given key scale and bottom padding in dp. */
    int heightFor(float scale, int padDp);
    void setSpaceCursor(boolean on);
    void setFloating(boolean on);
    void setBackdrop(boolean on);
    void setBare(boolean on);
    void setBareDigits(boolean on);
    int[] digitBand();
    void setPad(int w, int h);
    float BACKDROP = 0.55f;
    void setSpaceLang(boolean on, boolean vertical, int distDp);
    void setClearAll(boolean on, int holdMs);
    void setListening(boolean on);
    void setBottomBar(boolean v);
    void setPunctLeft(boolean on);
    void setPunctBeforeComma(boolean on);
    void setNumpad(int mode);
    void setLangKey(boolean on);
    void setTablet(boolean on);
    void setRound(int v);
    void setStripHidden(boolean h);
    int[] strip();
    int lastTouch(char[] ch, float[] d2);
    void setKeyBg(boolean on);
    void setSwapIcons(boolean on);
    boolean healthy();
    void setTextScale(float s);
    void setBottomPad(int dp);

    void setLongPressMs(int ms);
    void setFontScale(float f);
    void setBold(boolean on);
    void setMic(boolean on);
    void setIncognito(boolean allowed, boolean active);
    void setHints(boolean num, boolean sym);
    void setHintDia(boolean on);
    void setToolsOpen(boolean open);
    void setPopup(boolean on);
    int headNeeded();
    void setTouchBias(float x, float y);
    float touchBiasX();
    float touchBiasY();
    void setDelSlide(boolean on);
    void drawPops(android.graphics.Canvas c);
    void setOverlay(android.view.View v);
    void setLine(boolean on);
    void setLogo(boolean on);
    void setFontFamily(String fam);
    void setNumLong(boolean on);
    void setMicPos(int p);

    /** Puts the clipboard icon to the right of the mic icon instead of the left. */
    void setClipRight(boolean on);

    /** Pins the clipboard icon to the suggestion bar next to the mic; both then stay visible and swap places with setClipRight. */
    void setClipPin(boolean on);
    void setSplit(boolean on);
    void setOneHand(int mode);

    /** App shortcuts drawn in the suggestion strip: package names, labels, icons and 0..1 x positions. */
    void setApps(String[] pkg, String[] lbl, android.graphics.Bitmap[] ico, float[] frac);
    /** Shows or hides the app shortcuts in the suggestion strip. */
    void setAppsShown(boolean on);
    void playEntrance();
    void themeChanged();
    void cancelTouches();
}
