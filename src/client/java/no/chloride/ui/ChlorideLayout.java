package no.chloride.ui;

/**
 * The one layout engine of every Chloride settings screen (docs/03 kap. 5). Pure arithmetic on scaled GUI pixels, no
 * Minecraft classes, so tests can check it for any window size.
 *
 * <pre>
 * colW = 150, gap = 10, block = 310, x0 = (w - 310) / 2, right column x = x0 + 160
 * roomy = h >= 300; headerH = roomy ? 32 : 16; title y = roomy ? 12 : 4; footerH = roomy ? 33 : 26
 * doneY = h - footerH + (footerH - 20) / 2; areaTop = headerH; areaBottom = doneY - 4
 * need(p) = rows * p - (p - 20); pitch p = 24, else 23, else 22 – the first that fits
 * blockTop = clamp(h / 6 - 12, areaTop, areaBottom - need(p))
 * version texts at (2, h - 10) and (w - 2 - width, h - 10)
 * doneW = clamp(w - 2 * (max(left, right text width) + 8), 100, 200), centred
 * </pre>
 *
 * When not even p = 22 fits, or {@code w < 320}, the screen falls back to vanilla's scrolling list
 * ({@link #listMode()}).
 */
public final class ChlorideLayout {
	public static final int COLUMN_WIDTH = 150;
	public static final int GAP = 10;
	public static final int BLOCK_WIDTH = 2 * COLUMN_WIDTH + GAP;
	public static final int BUTTON_HEIGHT = 20;
	public static final int VERSION_COLOR = 0xFF808080;
	public static final int SAFE_MODE_COLOR = 0xFFFFFF55;
	private static final int[] PITCHES = {24, 23, 22};

	public final int width;
	public final int height;
	public final int rows;
	public final boolean roomy;
	public final int titleY;
	public final int x0;
	public final int pitch;
	public final int blockTop;
	public final int doneX;
	public final int doneY;
	public final int doneWidth;
	public final int leftTextWidth;
	public final int rightTextWidth;
	private final boolean list;

	private ChlorideLayout(int width, int height, int rows, int leftTextWidth, int rightTextWidth) {
		this.width = width;
		this.height = height;
		this.rows = rows;
		this.leftTextWidth = leftTextWidth;
		this.rightTextWidth = rightTextWidth;
		this.roomy = height >= 300;
		int headerH = roomy ? 32 : 16;
		this.titleY = roomy ? 12 : 4;
		int footerH = roomy ? 33 : 26;
		this.doneY = height - footerH + (footerH - BUTTON_HEIGHT) / 2;
		int areaTop = headerH;
		int areaBottom = doneY - 4;
		int p = -1;
		for (int candidate : PITCHES) {
			if (need(rows, candidate) <= areaBottom - areaTop) {
				p = candidate;
				break;
			}
		}
		this.list = p < 0 || width < 320;
		this.pitch = p < 0 ? PITCHES[PITCHES.length - 1] : p;
		this.x0 = (width - BLOCK_WIDTH) / 2;
		this.blockTop = clamp(height / 6 - 12, areaTop, Math.max(areaTop, areaBottom - need(rows, pitch)));
		this.doneWidth = clamp(width - 2 * (Math.max(leftTextWidth, rightTextWidth) + 8), 100, 200);
		this.doneX = (width - doneWidth) / 2;
	}

	/** Lays out {@code rows} button rows on a {@code width × height} screen (scaled GUI pixels). */
	public static ChlorideLayout compute(int width, int height, int rows, int leftTextWidth, int rightTextWidth) {
		return new ChlorideLayout(width, height, rows, leftTextWidth, rightTextWidth);
	}

	/** Height of the button block at pitch {@code p}. */
	public static int need(int rows, int p) {
		return rows * p - (p - BUTTON_HEIGHT);
	}

	/** The screen uses vanilla's scrolling list instead of the fixed two-column grid. */
	public boolean listMode() {
		return list;
	}

	public int rowY(int row) {
		return blockTop + row * pitch;
	}

	public int columnX(int column) {
		return x0 + column * (COLUMN_WIDTH + GAP);
	}

	/** Version text line (both corners). */
	public int versionY() {
		return height - 10;
	}

	public int rightTextX() {
		return width - 2 - rightTextWidth;
	}

	/** {x, y, w, h} of the left version text. */
	public int[] leftTextRect() {
		return new int[] {2, versionY(), leftTextWidth, 9};
	}

	/** {x, y, w, h} of the right version text. */
	public int[] rightTextRect() {
		return new int[] {rightTextX(), versionY(), rightTextWidth, 9};
	}

	/** {x, y, w, h} of the Done button. */
	public int[] doneRect() {
		return new int[] {doneX, doneY, doneWidth, BUTTON_HEIGHT};
	}

	@Override
	public String toString() {
		return "ChlorideLayout[" + width + "x" + height + ", rows " + rows + (list ? ", list" : ", grid p " + pitch + " top " + blockTop)
				+ ", done " + doneX + "+" + doneWidth + " @" + doneY + "]";
	}

	private static int clamp(int v, int lo, int hi) {
		return Math.max(lo, Math.min(hi, v));
	}
}
