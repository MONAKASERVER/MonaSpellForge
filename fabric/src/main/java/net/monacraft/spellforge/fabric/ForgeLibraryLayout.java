package net.monacraft.spellforge.fabric;

/** Screen coordinates shared by library rendering and widgets. */
record ForgeLibraryLayout(int x, int y, int width, int height, boolean wide) {
    static final int BUTTON_HEIGHT = 20;
    static final int ROW_STEP = 29;

    static ForgeLibraryLayout fit(int screenWidth, int screenHeight) {
        int width = Math.min(920, screenWidth - 16);
        int height = Math.min(570, screenHeight - 16);
        return new ForgeLibraryLayout((screenWidth - width) / 2, (screenHeight - height) / 2,
                width, height, width >= 620 && height >= 340);
    }

    int listWidth() { return wide ? width - 232 : width - 24; }
    int listTop() { return y + 80; }
    int paginationY() { return y + height - 80; }
    int footerY() { return y + height - 56; }
    int actionY() { return wide ? y + Math.min(165, height - 186) : footerY() - 51; }
    int listBottom() { return (wide ? paginationY() : actionY()) - 8; }
    int rows() { return Math.max(1, 1 + (listBottom() - listTop() - BUTTON_HEIGHT) / ROW_STEP); }

    Rect statusDetails(){return new Rect(x+width-62,y+height-28,50,20);}
    Rect search() { return new Rect(x + 12, y + 51, listWidth() - 94, BUTTON_HEIGHT); }
    Rect filter() { return new Rect(x + listWidth() - 74, y + 51, 86, BUTTON_HEIGHT); }
    Rect row(int index) { return new Rect(x + 12, listTop() + index * ROW_STEP, listWidth(), BUTTON_HEIGHT); }
    Rect rowSelect(int index) { var r = row(index); return new Rect(r.x(), r.y(), r.width() - 52, r.height()); }
    Rect rowRename(int index) { var r = row(index); return new Rect(r.right() - 48, r.y(), 48, r.height()); }
    Rect pagination(int index) { return new Rect(x + 12 + index * 30, paginationY(), 24, BUTTON_HEIGHT); }
    Rect action(int index) {
        if (wide) return new Rect(x + width - 204, actionY() + index * 26, 188, BUTTON_HEIGHT);
        int buttonWidth = (width - 32) / 3;
        return new Rect(x + 12 + index * (buttonWidth + 4), actionY(), buttonWidth, BUTTON_HEIGHT);
    }
    Rect footer(int index) {
        int column=switch(index){case 0->0;case 1->1;case 4->2;case 5->3;case 2->4;case 3->5;default->throw new IllegalArgumentException("Unknown footer button");};
        int buttonWidth=(width-44)/6;
        return new Rect(x+12+column*(buttonWidth+4),footerY(),buttonWidth,BUTTON_HEIGHT);
    }

    record Rect(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        boolean overlaps(Rect other) {
            return x < other.right() && right() > other.x && y < other.bottom() && bottom() > other.y;
        }
    }
}
