package com.liu0615j.invoiceprint;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 发票拼版打印 v0.1.2
 * Pick invoice/receipt photos, lay them out 2 or 4 per A4 page in
 * order, preview page by page, then print or save as PDF.
 * Everything is processed on the device: no network, no upload,
 * no permissions (system photo picker / document picker only).
 */
public class MainActivity extends Activity {

    private static final int REQ_PICK = 1;
    private static final int REQ_SAVE_PDF = 2;
    /** Render width for print/PDF pages (A4 at about 225 dpi). */
    private static final int PRINT_W = 1860;
    /** Render width for the on-screen A4 preview. */
    private static final int PREVIEW_W = 1000;

    private static final int BLUE = Color.rgb(37, 99, 235);
    private static final int BLUE_DARK = Color.rgb(29, 78, 216);
    private static final int BLUE_LIGHT = Color.rgb(219, 234, 254);
    private static final int BORDER = Color.rgb(203, 213, 225);
    private static final int TEXT = Color.rgb(15, 23, 42);
    private static final int MUTED = Color.rgb(100, 116, 139);

    private static final class Item {
        Uri uri;
        int srcW;
        int srcH;
        int exif;
        int rotation; // user rotation, degrees clockwise
        Bitmap thumb;

        Item copy() {
            Item c = new Item();
            c.uri = uri;
            c.srcW = srcW;
            c.srcH = srcH;
            c.exif = exif;
            c.rotation = rotation;
            return c;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private int perPage = 2;
    private int currentPage = 0;
    private boolean busy = false;
    private boolean printJobActive = false;
    private int previewToken = 0;
    private Bitmap previewBitmap = null;
    private final ExecutorService bg = Executors.newFixedThreadPool(2);

    /** ImageView that always measures itself at the A4 aspect ratio. */
    private final class A4ImageView extends ImageView {
        A4ImageView() { super(MainActivity.this); }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            if (width <= 0) {
                super.onMeasure(widthSpec, heightSpec);
                return;
            }
            int height = Math.round(width * 841.89f / 595.28f);
            setMeasuredDimension(width, height);
        }
    }

    private TextView statusText;
    private TextView pageLabel;
    private ScrollView scrollView;
    private ImageView previewImage;
    private TextView emptyText;
    private LinearLayout listContainer;
    private TextView listTitle;
    private Button pickBtn;
    private Button clearBtn;
    private Button per2Btn;
    private Button per4Btn;
    private Button prevBtn;
    private Button nextBtn;
    private Button printBtn;
    private Button pdfBtn;

    // ---------------------------------------------------------------- UI

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable rounded(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(10));
        g.setColor(fill);
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(TEXT);
        b.setBackground(rounded(Color.WHITE, BORDER));
        b.setMinHeight(dp(48));
        b.setPadding(dp(10), dp(6), dp(10), dp(6));
        return b;
    }

    private LinearLayout.LayoutParams lp(int w, int h, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        return p;
    }

    private LinearLayout.LayoutParams lpMargins(int w, int h, float weight,
                                                int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h, weight);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(248, 250, 252));
        root.setPadding(dp(14), dp(12), dp(14), dp(10));

        TextView title = new TextView(this);
        title.setText("发票拼版打印");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(TEXT);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("v0.1.2 · 照片只在本机处理，不上传");
        sub.setTextSize(13);
        sub.setTextColor(MUTED);
        root.addView(sub, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 2, 0, 6));

        statusText = new TextView(this);
        statusText.setTextSize(15);
        statusText.setTextColor(TEXT);
        root.addView(statusText, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0, 8));

        LinearLayout pickRow = new LinearLayout(this);
        pickRow.setOrientation(LinearLayout.HORIZONTAL);
        pickBtn = makeButton("选发票照片（可多选）");
        pickBtn.setTextColor(Color.WHITE);
        pickBtn.setBackground(rounded(BLUE, 0));
        pickBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { pickPhotos(); }
        });
        pickRow.addView(pickBtn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        clearBtn = makeButton("清空全部");
        clearBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                for (Item it : items) if (it.thumb != null) it.thumb.recycle();
                items.clear();
                currentPage = 0;
                refresh();
            }
        });
        pickRow.addView(clearBtn, lpMargins(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0, 0));
        root.addView(pickRow);

        LinearLayout perRow = new LinearLayout(this);
        perRow.setOrientation(LinearLayout.HORIZONTAL);
        perRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView perLabel = new TextView(this);
        perLabel.setText("每页放几张：");
        perLabel.setTextSize(15);
        perLabel.setTextColor(TEXT);
        perRow.addView(perLabel);
        per2Btn = makeButton("每页 2 张");
        per2Btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { perPage = 2; currentPage = 0; refresh(); scrollPreviewToTop(); }
        });
        perRow.addView(per2Btn, lpMargins(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 4, 0, 4, 0));
        per4Btn = makeButton("每页 4 张");
        per4Btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { perPage = 4; currentPage = 0; refresh(); scrollPreviewToTop(); }
        });
        perRow.addView(per4Btn, lpMargins(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 4, 0, 0, 0));
        root.addView(perRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 8, 0, 0));

        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_VERTICAL);
        prevBtn = makeButton("上一页");
        prevBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (currentPage > 0) { currentPage--; refresh(); scrollPreviewToTop(); }
            }
        });
        navRow.addView(prevBtn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        pageLabel = new TextView(this);
        pageLabel.setTextSize(15);
        pageLabel.setTextColor(TEXT);
        pageLabel.setGravity(Gravity.CENTER);
        navRow.addView(pageLabel, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        nextBtn = makeButton("下一页");
        nextBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                if (currentPage < pageTotal() - 1) { currentPage++; refresh(); scrollPreviewToTop(); }
            }
        });
        navRow.addView(nextBtn, lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(navRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 8, 0, 8));

        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        LinearLayout scrollBody = new LinearLayout(this);
        scrollBody.setOrientation(LinearLayout.VERTICAL);

        FrameLayout previewBox = new FrameLayout(this);
        previewBox.setBackground(rounded(Color.WHITE, BORDER));
        previewImage = new A4ImageView();
        previewImage.setAdjustViewBounds(true);
        previewImage.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewBox.addView(previewImage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        emptyText = new TextView(this);
        emptyText.setText("还没有选照片\n\n点上面的「选发票照片（可多选）」，\n选几张发票或收据照片，\n这里会按顺序排成 A4 预览。");
        emptyText.setTextSize(16);
        emptyText.setTextColor(MUTED);
        emptyText.setGravity(Gravity.CENTER);
        emptyText.setPadding(dp(20), dp(60), dp(20), dp(60));
        previewBox.addView(emptyText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        scrollBody.addView(previewBox);

        listTitle = new TextView(this);
        listTitle.setText("照片顺序（可以前移、后移、旋转、删除）");
        listTitle.setTextSize(14);
        listTitle.setTextColor(MUTED);
        scrollBody.addView(listTitle, lpMargins(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 12, 0, 4));

        listContainer = new LinearLayout(this);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scrollBody.addView(listContainer);

        scroll.addView(scrollBody);
        root.addView(scroll, lp(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        printBtn = makeButton("打印");
        printBtn.setTextColor(Color.WHITE);
        printBtn.setBackground(rounded(BLUE, 0));
        printBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startPrint(); }
        });
        bottom.addView(printBtn, lpMargins(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 0, 0, 4, 0));
        pdfBtn = makeButton("存 PDF");
        pdfBtn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { startSavePdf(); }
        });
        bottom.addView(pdfBtn, lpMargins(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 4, 0, 0, 0));
        root.addView(bottom, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 10, 0, 0));

        setContentView(root);
        refresh();
    }

    private int pageTotal() {
        return LayoutMath.pageCount(items.size(), perPage);
    }

    private void stylePerButtons() {
        boolean two = perPage == 2;
        per2Btn.setText((two ? "✓ " : "") + "每页 2 张");
        per4Btn.setText((!two ? "✓ " : "") + "每页 4 张");
        per2Btn.setTextColor(two ? BLUE_DARK : TEXT);
        per4Btn.setTextColor(!two ? BLUE_DARK : TEXT);
        per2Btn.setBackground(rounded(two ? BLUE_LIGHT : Color.WHITE,
                two ? BLUE : BORDER));
        per4Btn.setBackground(rounded(!two ? BLUE_LIGHT : Color.WHITE,
                !two ? BLUE : BORDER));
    }

    private void scrollPreviewToTop() {
        if (scrollView == null) return;
        scrollView.post(new Runnable() {
            public void run() { scrollView.scrollTo(0, 0); }
        });
    }

    private void refreshButtons() {
        boolean has = !items.isEmpty();
        pickBtn.setEnabled(!busy && !printJobActive);
        clearBtn.setEnabled(has && !busy && !printJobActive);
        per2Btn.setEnabled(!busy);
        per4Btn.setEnabled(!busy);
        prevBtn.setEnabled(has && currentPage > 0);
        nextBtn.setEnabled(has && currentPage < pageTotal() - 1);
        printBtn.setEnabled(has && !busy && !printJobActive);
        pdfBtn.setEnabled(has && !busy && !printJobActive);
    }

    private void refresh() {
        int pages = pageTotal();
        if (currentPage > pages - 1) currentPage = Math.max(0, pages - 1);
        if (items.isEmpty()) {
            statusText.setText("还没有选照片。点「选发票照片（可多选）」选几张发票或收据照片。");
            pageLabel.setText("还没有照片");
        } else {
            statusText.setText("共 " + items.size() + " 张照片 · 共 " + pages
                    + " 页（每页 " + perPage + " 张）");
            pageLabel.setText("第 " + (currentPage + 1) + " / " + pages + " 页");
        }
        stylePerButtons();
        refreshButtons();
        rebuildList();
        renderPreview();
    }

    // ------------------------------------------------------------- list

    private Button smallButton(String text) {
        Button b = makeButton(text);
        b.setTextSize(14);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(dp(42));
        b.setPadding(dp(2), dp(4), dp(2), dp(4));
        return b;
    }

    private void rebuildList() {
        listContainer.removeAllViews();
        listTitle.setVisibility(items.isEmpty() ? View.GONE : View.VISIBLE);
        for (int i = 0; i < items.size(); i++) {
            final int index = i;
            final Item item = items.get(i);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(rounded(Color.WHITE, BORDER));
            row.setPadding(dp(8), dp(6), dp(8), dp(6));

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(topRow, lp(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0));

            final ImageView thumb = new ImageView(this);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackgroundColor(Color.rgb(241, 245, 249));
            topRow.addView(thumb, new LinearLayout.LayoutParams(dp(48), dp(48)));
            if (item.thumb != null) {
                thumb.setImageBitmap(item.thumb);
            } else {
                loadThumb(item, thumb);
            }

            TextView label = new TextView(this);
            label.setText("第 " + (i + 1) + " 张 · 在第 " + (i / perPage + 1) + " 页");
            label.setTextSize(14);
            label.setTextColor(TEXT);
            topRow.addView(label, lpMargins(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f, 10, 0, 0, 0));

            LinearLayout actionRow = new LinearLayout(this);
            actionRow.setOrientation(LinearLayout.HORIZONTAL);
            row.addView(actionRow, lpMargins(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 6, 0, 0));

            Button fwd = smallButton("前移");
            fwd.setEnabled(i > 0);
            fwd.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Item t = items.remove(index);
                    items.add(index - 1, t);
                    refresh();
                }
            });
            actionRow.addView(fwd, lpMargins(0, dp(44), 1f, 0, 0, 4, 0));

            Button back = smallButton("后移");
            back.setEnabled(i < items.size() - 1);
            back.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Item t = items.remove(index);
                    items.add(index + 1, t);
                    refresh();
                }
            });
            actionRow.addView(back, lpMargins(0, dp(44), 1f, 0, 0, 4, 0));

            Button rot = smallButton("旋转");
            rot.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    item.rotation = (item.rotation + 90) % 360;
                    if (item.thumb != null) {
                        item.thumb.recycle();
                        item.thumb = null;
                    }
                    refresh();
                }
            });
            actionRow.addView(rot, lpMargins(0, dp(44), 1f, 0, 0, 4, 0));

            Button del = smallButton("删除");
            del.setTextColor(Color.rgb(220, 38, 38));
            del.setOnClickListener(new View.OnClickListener() {
                public void onClick(View v) {
                    Item t = items.remove(index);
                    if (t.thumb != null) t.thumb.recycle();
                    refresh();
                }
            });
            actionRow.addView(del, lpMargins(0, dp(44), 1f, 0, 0, 0, 0));

            listContainer.addView(row, lpMargins(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0, 6));
        }
    }

    private void loadThumb(final Item item, final ImageView view) {
        bg.execute(new Runnable() {
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = decodeItem(item, 180, 180);
                } catch (Exception ignored) { }
                final Bitmap result = bmp;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (result == null) return;
                        if (items.contains(item) && item.thumb == null) {
                            item.thumb = result;
                            view.setImageBitmap(result);
                        } else {
                            result.recycle();
                        }
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------- preview

    private void renderPreview() {
        if (items.isEmpty()) {
            previewToken++;
            previewImage.setVisibility(View.GONE);
            emptyText.setVisibility(View.VISIBLE);
            return;
        }
        emptyText.setVisibility(View.GONE);
        previewImage.setVisibility(View.VISIBLE);
        final int token = ++previewToken;
        final List<Item> snapshot = snapshot();
        final int page = currentPage;
        final int per = perPage;
        bg.execute(new Runnable() {
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = renderPage(snapshot, per, page, PREVIEW_W, true);
                } catch (OutOfMemoryError ignored) { }
                final Bitmap result = bmp;
                runOnUiThread(new Runnable() {
                    public void run() {
                        if (result == null) return;
                        if (token != previewToken) {
                            result.recycle();
                            return;
                        }
                        Bitmap old = previewBitmap;
                        previewBitmap = result;
                        previewImage.setImageBitmap(result);
                        if (old != null && old != result) old.recycle();
                    }
                });
            }
        });
    }

    private List<Item> snapshot() {
        List<Item> out = new ArrayList<>();
        for (Item it : items) out.add(it.copy());
        return out;
    }

    // ----------------------------------------------------------- decode

    /**
     * Decodes one photo downsampled to fit about maxW x maxH, with EXIF
     * orientation and the user's rotation applied. Aspect is preserved
     * by the caller when drawing into a cell.
     */
    private Bitmap decodeItem(Item item, int maxW, int maxH) throws Exception {
        int cap = Math.max(maxW, maxH);
        int sample = LayoutMath.sampleSize(item.srcW, item.srcH, cap, cap);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        Bitmap bmp;
        InputStream in = getContentResolver().openInputStream(item.uri);
        if (in == null) throw new Exception("open failed");
        try {
            bmp = BitmapFactory.decodeStream(in, null, opts);
        } finally {
            in.close();
        }
        if (bmp == null) throw new Exception("decode failed");

        if (item.exif != ExifInterface.ORIENTATION_NORMAL
                && item.exif != ExifInterface.ORIENTATION_UNDEFINED) {
            float[] m = ExifMath.matrixFor(item.exif);
            double[] t = ExifMath.mapPoint(0, 0, bmp.getWidth(),
                    bmp.getHeight(), item.exif);
            Matrix matrix = new Matrix();
            matrix.setValues(new float[]{
                    m[0], m[1], (float) t[0],
                    m[2], m[3], (float) t[1],
                    0, 0, 1});
            Bitmap oriented = Bitmap.createBitmap(bmp, 0, 0,
                    bmp.getWidth(), bmp.getHeight(), matrix, true);
            if (oriented != bmp) bmp.recycle();
            bmp = oriented;
        }
        if (item.rotation != 0) {
            Matrix matrix = new Matrix();
            matrix.setRotate(item.rotation);
            Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0,
                    bmp.getWidth(), bmp.getHeight(), matrix, true);
            if (rotated != bmp) bmp.recycle();
            bmp = rotated;
        }
        return bmp;
    }

    /** Renders one A4 page (white background, photos in order). */
    private Bitmap renderPage(List<Item> snapshot, int per, int pageIndex,
                              int targetW, boolean drawBorder) {
        int targetH = Math.round((float) (targetW * LayoutMath.A4_RATIO));
        Bitmap page = Bitmap.createBitmap(targetW, targetH,
                Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(page);
        canvas.drawColor(Color.WHITE);
        Paint imgPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setColor(BORDER);
        borderPaint.setStrokeWidth(Math.max(1f, targetW / 600f));
        Paint errPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        errPaint.setColor(Color.rgb(220, 38, 38));
        errPaint.setTextSize(targetW / 26f);
        errPaint.setTextAlign(Paint.Align.CENTER);

        int start = pageIndex * per;
        for (int slot = 0; slot < per; slot++) {
            int idx = start + slot;
            if (idx >= snapshot.size()) break;
            Item item = snapshot.get(idx);
            double[] cell = LayoutMath.cellRect(targetW, targetH, per, slot);
            Bitmap bmp = null;
            try {
                bmp = decodeItem(item, (int) cell[2], (int) cell[3]);
                double[] fit = LayoutMath.fitRect(cell,
                        bmp.getWidth(), bmp.getHeight());
                RectF dest = new RectF((float) fit[0], (float) fit[1],
                        (float) (fit[0] + fit[2]), (float) (fit[1] + fit[3]));
                canvas.drawBitmap(bmp, null, dest, imgPaint);
                if (drawBorder) canvas.drawRect(dest, borderPaint);
            } catch (Exception e) {
                RectF cellRect = new RectF((float) cell[0], (float) cell[1],
                        (float) (cell[0] + cell[2]),
                        (float) (cell[1] + cell[3]));
                canvas.drawRect(cellRect, borderPaint);
                canvas.drawText("这张照片读不了",
                        (float) (cell[0] + cell[2] / 2),
                        (float) (cell[1] + cell[3] / 2), errPaint);
            } finally {
                if (bmp != null) bmp.recycle();
            }
        }
        return page;
    }

    private List<PdfWriter.Page> buildPdfPages(List<Item> snapshot, int per,
                                               List<Integer> pageIndices,
                                               CancellationSignal cancel)
            throws Exception {
        List<PdfWriter.Page> out = new ArrayList<>();
        for (int pageIndex : pageIndices) {
            if (cancel != null && cancel.isCanceled())
                throw new Exception("cancelled");
            Bitmap page = renderPage(snapshot, per, pageIndex, PRINT_W, false);
            try {
                ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                page.compress(Bitmap.CompressFormat.JPEG, 88, jpeg);
                out.add(new PdfWriter.Page(jpeg.toByteArray(),
                        page.getWidth(), page.getHeight()));
            } finally {
                page.recycle();
            }
        }
        return out;
    }

    // ------------------------------------------------------------ pick

    private void pickPhotos() {
        if (busy || printJobActive) return;
        Intent it;
        if (Build.VERSION.SDK_INT >= 33) {
            it = new Intent(MediaStore.ACTION_PICK_IMAGES);
            it.setType("image/*");
            it.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, 50);
        } else {
            it = openDocumentIntent();
        }
        try {
            startActivityForResult(it, REQ_PICK);
        } catch (Exception e) {
            try {
                startActivityForResult(openDocumentIntent(), REQ_PICK);
            } catch (Exception e2) {
                toast("打不开选照片，请再试一次。");
            }
        }
    }

    private Intent openDocumentIntent() {
        Intent it = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("image/*");
        it.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        return it;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null) return;
        if (req == REQ_PICK) {
            List<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++)
                    uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) {
                uris.add(data.getData());
            }
            for (Uri uri : uris) {
                try {
                    getContentResolver().takePersistableUriPermission(uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (Exception ignored) { }
            }
            if (!uris.isEmpty()) loadPicked(uris);
        } else if (req == REQ_SAVE_PDF && data.getData() != null) {
            writePdf(data.getData());
        }
    }

    /** Validates picked photos; corrupt ones are skipped with a note. */
    private void loadPicked(final List<Uri> uris) {
        busy = true;
        statusText.setText("正在打开照片…");
        refreshButtons();
        bg.execute(new Runnable() {
            public void run() {
                final List<Item> loaded = new ArrayList<>();
                int invalid = 0;
                for (Uri uri : uris) {
                    try {
                        loaded.add(validate(uri));
                    } catch (Exception e) {
                        invalid++;
                    } catch (OutOfMemoryError oom) {
                        invalid++;
                    }
                }
                final int badCount = invalid;
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        items.addAll(loaded);
                        refresh();
                        if (badCount > 0) {
                            toast("有 " + badCount
                                    + " 张照片读不了，已经跳过，其他照片正常。");
                        } else if (!loaded.isEmpty()) {
                            toast("已加入 " + loaded.size() + " 张照片。");
                        }
                    }
                });
            }
        });
    }

    private Item validate(Uri uri) throws Exception {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        InputStream in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("open failed");
        try {
            BitmapFactory.decodeStream(in, null, bounds);
        } finally {
            in.close();
        }
        if (!LayoutMath.isValidBounds(bounds.outWidth, bounds.outHeight))
            throw new Exception("not an image");

        // Decode a tiny version too, so truncated/corrupt files that
        // only have a readable header are caught here, not at print.
        BitmapFactory.Options tiny = new BitmapFactory.Options();
        tiny.inSampleSize = LayoutMath.sampleSize(
                bounds.outWidth, bounds.outHeight, 64, 64);
        Bitmap probe = null;
        in = getContentResolver().openInputStream(uri);
        if (in == null) throw new Exception("open failed");
        try {
            probe = BitmapFactory.decodeStream(in, null, tiny);
        } finally {
            in.close();
        }
        if (probe == null) throw new Exception("corrupt image");
        probe.recycle();

        int exif = ExifInterface.ORIENTATION_NORMAL;
        try {
            in = getContentResolver().openInputStream(uri);
            if (in != null) {
                try {
                    ExifInterface e = new ExifInterface(in);
                    exif = e.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL);
                } finally {
                    in.close();
                }
            }
        } catch (Exception ignored) { }

        Item item = new Item();
        item.uri = uri;
        item.srcW = bounds.outWidth;
        item.srcH = bounds.outHeight;
        item.exif = exif;
        item.rotation = 0;
        return item;
    }

    // ----------------------------------------------------------- print

    private void startPrint() {
        if (items.isEmpty()) { toast("先选发票照片。"); return; }
        if (busy) { toast("正在处理，稍等一下再点打印。"); return; }
        if (printJobActive) {
            toast("打印页面已经打开了，在那个页面选打印机就行。");
            return;
        }
        PrintManager pm = (PrintManager) getSystemService(PRINT_SERVICE);
        if (pm == null) {
            toast("这台手机找不到打印服务，先存成 PDF 再打印。");
            return;
        }
        final List<Item> jobItems = snapshot();
        final int per = perPage;
        final int totalPages = LayoutMath.pageCount(jobItems.size(), per);
        final String docName = "发票拼版打印.pdf";

        PrintDocumentAdapter adapter = new PrintDocumentAdapter() {
            private boolean firstLayout = true;

            @Override public void onLayout(PrintAttributes oldA,
                                           PrintAttributes newA,
                                           CancellationSignal cancel,
                                           LayoutResultCallback cb,
                                           Bundle extras) {
                if (cancel.isCanceled()) { cb.onLayoutCancelled(); return; }
                PrintDocumentInfo info = new PrintDocumentInfo.Builder(docName)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(totalPages)
                        .build();
                // A4 pages never reflow when printer attributes change;
                // reporting changed every time makes the framework ask
                // for the same pages again and again.
                boolean changed = firstLayout;
                firstLayout = false;
                cb.onLayoutFinished(info, changed);
            }

            @Override public void onWrite(final PageRange[] ranges,
                                          final ParcelFileDescriptor dest,
                                          final CancellationSignal cancel,
                                          final WriteResultCallback cb) {
                Thread worker = new Thread(new Runnable() {
                    public void run() {
                        writePrintPages(ranges, dest, cancel, cb);
                    }
                }, "invoice-print-write");
                worker.setDaemon(true);
                worker.start();
            }

            private void writePrintPages(PageRange[] ranges,
                                         ParcelFileDescriptor dest,
                                         CancellationSignal cancel,
                                         WriteResultCallback cb) {
                // The system may call this several times (preview, then
                // the chosen pages). Write ONLY the requested pages
                // each time and report exactly those.
                TreeSet<Integer> wanted = new TreeSet<>();
                if (ranges != null) {
                    for (PageRange r : ranges) {
                        int from = Math.max(0, r.getStart());
                        int to = Math.min(totalPages - 1, r.getEnd());
                        for (int i = from; i <= to; i++) wanted.add(i);
                    }
                }
                if (wanted.isEmpty()) {
                    closeQuietly(dest);
                    cb.onWriteFailed("没有要打印的页，重新选一下再打。");
                    return;
                }
                String failure = null;
                boolean cancelled = false;
                try {
                    List<PdfWriter.Page> pages = buildPdfPages(
                            jobItems, per, new ArrayList<>(wanted), cancel);
                    if (cancel.isCanceled()) {
                        cancelled = true;
                    } else {
                        FileOutputStream out =
                                new FileOutputStream(dest.getFileDescriptor());
                        PdfWriter.write(out, pages);
                        out.flush();
                    }
                } catch (OutOfMemoryError oom) {
                    failure = "照片太多了打不动，少选几张再试。";
                } catch (Exception e) {
                    if (cancel.isCanceled()) cancelled = true;
                    else failure = "打印生成失败，先存成 PDF 再打印。";
                } finally {
                    closeQuietly(dest);
                }
                if (cancelled) {
                    cb.onWriteCancelled();
                } else if (failure != null) {
                    cb.onWriteFailed(failure);
                } else {
                    // Report the written pages as merged ranges.
                    List<PageRange> written = new ArrayList<>();
                    int runStart = -1, prev = -1;
                    for (int i : wanted) {
                        if (runStart == -1) { runStart = i; prev = i; }
                        else if (i == prev + 1) { prev = i; }
                        else {
                            written.add(new PageRange(runStart, prev));
                            runStart = i; prev = i;
                        }
                    }
                    if (runStart != -1) written.add(new PageRange(runStart, prev));
                    cb.onWriteFinished(written.toArray(new PageRange[0]));
                }
            }

            private void closeQuietly(ParcelFileDescriptor fd) {
                try { fd.close(); } catch (Exception ignored) { }
            }

            @Override public void onFinish() {
                printJobActive = false;
                runOnUiThread(new Runnable() {
                    public void run() { refreshButtons(); }
                });
            }
        };

        PrintAttributes attrs = new PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setResolution(new PrintAttributes.Resolution(
                        "300dpi", "300dpi", 300, 300))
                .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
                .build();
        try {
            printJobActive = true;
            refreshButtons();
            pm.print("发票拼版打印", adapter, attrs);
            toast("在打印页面里选你的打印机，份数保持 1，纸张选 A4。");
        } catch (Exception e) {
            printJobActive = false;
            refreshButtons();
            toast("打不开打印页面，先存成 PDF 再打印。");
        }
    }

    // --------------------------------------------------------- save PDF

    private void startSavePdf() {
        if (items.isEmpty()) { toast("先选发票照片。"); return; }
        if (busy || printJobActive) { toast("正在处理，稍等一下。"); return; }
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("application/pdf");
        it.putExtra(Intent.EXTRA_TITLE, "发票拼版打印.pdf");
        try {
            startActivityForResult(it, REQ_SAVE_PDF);
        } catch (Exception e) {
            toast("打不开保存页面，换个位置再试。");
        }
    }

    private void writePdf(final Uri uri) {
        final List<Item> jobItems = snapshot();
        final int per = perPage;
        final int totalPages = LayoutMath.pageCount(jobItems.size(), per);
        busy = true;
        statusText.setText("正在生成 PDF…");
        refreshButtons();
        bg.execute(new Runnable() {
            public void run() {
                String error = null;
                try {
                    List<Integer> all = new ArrayList<>();
                    for (int i = 0; i < totalPages; i++) all.add(i);
                    List<PdfWriter.Page> pages =
                            buildPdfPages(jobItems, per, all, null);
                    OutputStream out = getContentResolver()
                            .openOutputStream(uri, "wt");
                    if (out == null) throw new Exception("no stream");
                    try {
                        PdfWriter.write(out, pages);
                    } finally {
                        out.close();
                    }
                } catch (OutOfMemoryError oom) {
                    error = "照片太多了生成不了 PDF，少选几张再试。";
                } catch (Exception e) {
                    error = "PDF 保存失败，换个位置再试一次。";
                }
                final String err = error;
                runOnUiThread(new Runnable() {
                    public void run() {
                        busy = false;
                        refresh();
                        if (err == null) {
                            statusText.setText("PDF 已保存，一共 " + totalPages
                                    + " 页。共 " + jobItems.size()
                                    + " 张照片，每页 " + per + " 张。");
                            toast("PDF 保存好了。");
                        } else {
                            statusText.setText(err);
                            toast(err);
                        }
                    }
                });
            }
        });
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    @Override protected void onDestroy() {
        previewToken++;
        bg.shutdownNow();
        super.onDestroy();
    }
}
