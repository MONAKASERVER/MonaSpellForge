package net.monacraft.spellforge.fabric;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ForgeLibraryLayoutTest {
    @Test void controlsStaySeparateAcrossGuiScalesAndWindowSizes() {
        for (int width : new int[]{320, 360, 426, 620, 640, 854, 960, 1280, 1920}) {
            for (int height = 240; height <= 720; height++) {
                ForgeLibraryLayout layout = ForgeLibraryLayout.fit(width, height);
                List<ForgeLibraryLayout.Rect> controls = new ArrayList<>();
                controls.add(layout.statusDetails());controls.add(layout.search()); controls.add(layout.filter());
                for (int i = 0; i < layout.rows(); i++) { controls.add(layout.rowSelect(i)); controls.add(layout.rowRename(i)); }
                for (int i = 0; i < 2; i++) controls.add(layout.pagination(i));
                for (int i = 0; i < (layout.wide() ? 4 : 3); i++) controls.add(layout.action(i));
                for (int i = 0; i < 6; i++) controls.add(layout.footer(i));
                String size = width + "x" + height;
                for (int i = 0; i < controls.size(); i++) {
                    var first = controls.get(i);
                    assertTrue(first.width() > 0 && first.height() > 0, size);
                    assertTrue(first.x() >= layout.x() && first.right() <= layout.x() + layout.width(), size + ": " + first);
                    assertTrue(first.y() >= layout.y() && first.bottom() <= layout.y() + layout.height(), size + ": " + first);
                    for (int j = i + 1; j < controls.size(); j++) assertFalse(first.overlaps(controls.get(j)), size + ": " + first + " / " + controls.get(j));
                }
                assertTrue(layout.row(layout.rows() - 1).bottom() <= layout.listBottom(), size);
            }
        }
    }

    @Test void shortWideWindowsUseCompactActionsInsteadOfOverflowingSidebar() {
        assertFalse(ForgeLibraryLayout.fit(960, 320).wide());
        var normal = ForgeLibraryLayout.fit(960, 360);
        assertTrue(normal.wide());
        assertTrue(normal.action(3).bottom() + 8 <= normal.footerY());
    }
}
