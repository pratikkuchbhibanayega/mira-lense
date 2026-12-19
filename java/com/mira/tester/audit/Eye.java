package com.mira.tester.audit;

import java.util.List;

/**
 * The screen read as a picture, for the screens the accessibility tree does not describe.
 *
 * Null when there is no picture to read: no screenshot on this phone, OCR not available, or the read failed.
 * A null answer is never a reason to guess - it is a reason to say the control was in neither.
 */
public interface Eye {
    List<Seen> look();
}
