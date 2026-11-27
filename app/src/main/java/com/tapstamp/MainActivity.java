package com.tapstamp;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Feed history grouped by day. Log a feed now or at an earlier time (with an optional amount),
 * tap a feed to change or delete it, and use Menu for undo, sharing, reminder and theme settings.
 */
public class MainActivity extends Activity {

    private interface OnAmount {
        void picked(int ml);
    }

    /** One line in the list: either a day header or a feed. */
    private static final class Row {
        final String text;
        final int index;      // position in Store.feeds(), or -1 for a header
        final boolean header;

        Row(String text, int index, boolean header) {
            this.text = text;
            this.index = index;
            this.header = header;
        }
    }

    private static final String SETTINGS = "tapstamp_settings";
    private static final String KEY_THEME = "theme"; // 0 match phone, 1 light, 2 dark

    private boolean dark;
    private int bg, ink, sub, btn, peach, peachInk, divider, headerBg;

    private ArrayAdapter<Row> adapter;
    private final List<Row> rows = new ArrayList<>();
    private TextView count;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dark = isDark();
        if (dark) {
            bg = 0xFF141B2D; ink = 0xFFE8EEF9; sub = 0xFF9AA8C4; btn = 0xFF2A3753;
            peach = 0xFFE8A08A; peachInk = 0xFF2A1A14; divider = 0xFF2A3550; headerBg = 0xFF1C2640;
        } else {
            bg = 0xFFFFF8F1; ink = 0xFF2F3E5C; sub = 0xFF6B7A99; btn = 0xFFCFE8F7;
            peach = 0xFFF7B7A3; peachInk = 0xFF2F3E5C; divider = 0xFFF0E4D8; headerBg = 0xFFFBEBDD;
        }

        float d = getResources().getDisplayMetrics().density;
        int pad = (int) (18 * d);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, (int) (36 * d), pad, pad);
        root.setBackgroundColor(bg);

        // Title row with the Menu button.
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(this);
        title.setText("Feed Log");
        title.setTextSize(26);
        title.setTextColor(ink);
        title.setTypeface(null, Typeface.BOLD);
        top.addView(title, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button menu = pill("Menu", btn, ink, d, 14);
        menu.setOnClickListener(v -> showMenu());
        top.addView(menu, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(top);

        TextView hint = new TextView(this);
        hint.setText("Tap a feed to change its time or amount, or to delete it.");
        hint.setTextSize(13);
        hint.setTextColor(sub);
        hint.setPadding(0, (int) (2 * d), 0, (int) (12 * d));
        root.addView(hint);

        Button logNow = pill("Log a feed now", peach, peachInk, d, 15);
        logNow.setOnClickListener(v -> {
            final long now = System.currentTimeMillis(); // time of the tap, not of the choice
            pickAmount(ml -> addFeed(now, ml));
        });
        root.addView(logNow, rowParams(d));

        Button logEarlier = pill("Log an earlier feed", btn, ink, d, 15);
        logEarlier.setOnClickListener(v -> logEarlier());
        root.addView(logEarlier, rowParams(d));

        count = new TextView(this);
        count.setTextSize(14);
        count.setTextColor(ink);
        count.setTypeface(null, Typeface.BOLD);
        count.setPadding(0, (int) (8 * d), 0, (int) (6 * d));
        root.addView(count);

        ListView list = new ListView(this);
        list.setDivider(new ColorDrawable(divider));
        list.setDividerHeight((int) d);
        adapter = new ArrayAdapter<Row>(this, android.R.layout.simple_list_item_1, rows) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                TextView tv = (TextView) super.getView(position, convertView, parent);
                Row r = getItem(position);
                tv.setText(r.text);
                if (r.header) {
                    tv.setTextSize(13);
                    tv.setTypeface(null, Typeface.BOLD);
                    tv.setTextColor(sub);
                    tv.setBackgroundColor(headerBg);
                } else {
                    tv.setTextSize(16);
                    tv.setTypeface(null, Typeface.NORMAL);
                    tv.setTextColor(ink);
                    tv.setBackgroundColor(0x00000000);
                }
                return tv;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Row r = rows.get(position);
            if (!r.header) editFeed(r.index);
        });
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        // Android 13+ needs permission before notifications can show.
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            Sync.syncNow(MainActivity.this, null);
            handler.postDelayed(this, 10000);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        StampWidget.refreshAll(this);
        Reminder.reschedule(this);
        Reminder.scheduleSync(this);
        reload();
        // While this screen is open, check the other phone every 10 seconds.
        Sync.listener = () -> runOnUiThread(this::reload);
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(poll);
        Sync.listener = null;
    }

    // ---------------------------------------------------------------- logging feeds

    private void addFeed(long time, int ml) {
        Store.add(this, time, ml);
        if (ml > 0) Store.setLastMl(this, ml);
        afterChange();
    }

    private void logEarlier() {
        Calendar now = Calendar.getInstance();
        new TimePickerDialog(this, dialogTheme(), (view, hour, minute) -> {
            Calendar c = Calendar.getInstance();
            c.set(Calendar.HOUR_OF_DAY, hour);
            c.set(Calendar.MINUTE, minute);
            c.set(Calendar.SECOND, 0);
            c.set(Calendar.MILLISECOND, 0);
            long t = c.getTimeInMillis();
            if (t > System.currentTimeMillis()) t -= 24L * 60 * 60 * 1000; // that was yesterday
            final long when = t;
            pickAmount(ml -> addFeed(when, ml));
        }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false).show();
    }

    private void pickAmount(final OnAmount cb) {
        final int[] amounts = {90, 120, 60, 150, 0};
        String[] labels = {"90 ml", "120 ml", "60 ml", "150 ml", "No amount"};
        builder().setTitle("How much?")
                .setItems(labels, (dlg, which) -> cb.picked(amounts[which]))
                .show();
    }

    private void editFeed(final int index) {
        final List<Store.Feed> feeds = Store.feeds(this);
        if (index < 0 || index >= feeds.size()) return;
        final Store.Feed f = feeds.get(index);
        String[] items = {"Change time", "Change amount", "Delete this feed"};
        builder().setTitle(Store.dayLabel(f.time) + "  ·  " + Store.time(f.time)
                        + (f.ml > 0 ? "  ·  " + f.ml + " ml" : ""))
                .setItems(items, (dlg, which) -> {
                    if (which == 0) {
                        final Calendar c = Calendar.getInstance();
                        c.setTimeInMillis(f.time);
                        new TimePickerDialog(this, dialogTheme(), (view, hour, minute) -> {
                            c.set(Calendar.HOUR_OF_DAY, hour);
                            c.set(Calendar.MINUTE, minute);
                            c.set(Calendar.SECOND, 0);
                            c.set(Calendar.MILLISECOND, 0);
                            Store.replace(this, index, new Store.Feed(c.getTimeInMillis(), f.ml));
                            afterChange();
                        }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), false).show();
                    } else if (which == 1) {
                        pickAmount(ml -> {
                            Store.replace(this, index, new Store.Feed(f.time, ml));
                            if (ml > 0) Store.setLastMl(this, ml);
                            afterChange();
                        });
                    } else {
                        Store.remove(this, index);
                        afterChange();
                    }
                })
                .show();
    }

    // ---------------------------------------------------------------- menu

    private void showMenu() {
        String[] items = {
                "Undo last feed",
                "Share log",
                "Restore from clipboard",
                "Sync with partner: " + syncLabel(),
                "Reminder notification: " + (Reminder.enabled(this) ? "On" : "Off"),
                "Reminder every: " + Reminder.intervalLabel(this),
                "Quiet hours: " + Reminder.quietLabel(this),
                "Theme: " + themeLabel(),
                "Delete all feeds"
        };
        builder().setItems(items, (dlg, which) -> {
            switch (which) {
                case 0:
                    int n = Store.feeds(this).size();
                    if (n > 0) {
                        Store.remove(this, n - 1);
                        afterChange();
                    }
                    break;
                case 1:
                    shareLog();
                    break;
                case 2:
                    restoreFromClipboard();
                    break;
                case 3:
                    syncMenu();
                    break;
                case 4:
                    Reminder.setEnabled(this, !Reminder.enabled(this));
                    Toast.makeText(this, "Reminder notification: "
                            + (Reminder.enabled(this) ? "On" : "Off"), Toast.LENGTH_SHORT).show();
                    break;
                case 5:
                    pickInterval();
                    break;
                case 6:
                    pickQuiet();
                    break;
                case 7:
                    pickTheme();
                    break;
                default:
                    builder().setTitle("Delete all feeds?")
                            .setPositiveButton("Delete all", (d2, w) -> {
                                Store.clear(this);
                                afterChange();
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
            }
        }).show();
    }

    // ---------------------------------------------------------------- sync with partner

    private String syncLabel() {
        if (!Sync.enabled(this)) return "Off";
        String st = Sync.status(this);
        return st.isEmpty() ? "On" : "On (" + st + ")";
    }

    private void syncMenu() {
        if (Sync.enabled(this)) {
            String[] items = {"Share pairing code", "Sync now", "Turn off sync"};
            builder().setTitle("Sync with partner")
                    .setItems(items, (dlg, which) -> {
                        if (which == 0) {
                            sharePairing();
                        } else if (which == 1) {
                            syncNowWithToast();
                        } else {
                            builder().setTitle("Turn off sync?")
                                    .setMessage("Feeds stay on this phone, but stop matching your partner's phone.")
                                    .setPositiveButton("Turn off", (d2, w) -> {
                                        Sync.disable(this);
                                        Toast.makeText(this, "Sync is off", Toast.LENGTH_SHORT).show();
                                    })
                                    .setNegativeButton("Cancel", null)
                                    .show();
                        }
                    }).show();
        } else {
            String[] items = {"Set up sync (first phone)", "Join with a pairing code (second phone)"};
            builder().setTitle("Sync with partner")
                    .setItems(items, (dlg, which) -> {
                        if (which == 0) setupFirstPhone();
                        else joinWithCode();
                    }).show();
        }
    }

    private EditText input(String hint, String prefill) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(prefill);
        et.setSingleLine(false);
        et.setMaxLines(4);
        et.setTextColor(ink);
        et.setHintTextColor(sub);
        return et;
    }

    private FrameLayout boxed(EditText et) {
        FrameLayout f = new FrameLayout(this);
        int m = (int) (20 * getResources().getDisplayMetrics().density);
        f.setPadding(m, m / 2, m, 0);
        f.addView(et);
        return f;
    }

    private void setupFirstPhone() {
        final EditText et = input("https://your-project-default-rtdb.firebaseio.com", "");
        builder().setTitle("Your database address")
                .setMessage("Paste the Realtime Database address from Firebase (the setup steps explain where).")
                .setView(boxed(et))
                .setPositiveButton("Start sync", (d, w) -> {
                    String u = et.getText().toString().trim();
                    if (!u.startsWith("https://")) {
                        Toast.makeText(this, "The address must start with https://", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Sync.enable(this, u, Sync.newCode());
                    syncNowWithToast();
                    sharePairing();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void joinWithCode() {
        String prefill = "";
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = cm.getPrimaryClip();
        if (clip != null && clip.getItemCount() > 0 && clip.getItemAt(0).getText() != null) {
            String t = clip.getItemAt(0).getText().toString();
            if (Sync.parsePairing(t) != null) prefill = t.trim();
        }
        final EditText et = input("feedlog|https://...|code", prefill);
        builder().setTitle("Pairing code")
                .setMessage("Paste the pairing code your partner shared.")
                .setView(boxed(et))
                .setPositiveButton("Join", (d, w) -> {
                    String[] pr = Sync.parsePairing(et.getText().toString());
                    if (pr == null) {
                        Toast.makeText(this, "That is not a pairing code", Toast.LENGTH_LONG).show();
                        return;
                    }
                    Sync.enable(this, pr[0], pr[1]);
                    syncNowWithToast();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void sharePairing() {
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, Sync.pairingText(this));
        startActivity(Intent.createChooser(send, "Send pairing code to your partner"));
    }

    private void syncNowWithToast() {
        Toast.makeText(this, "Syncing…", Toast.LENGTH_SHORT).show();
        Sync.syncNow(this, () -> runOnUiThread(() -> {
            String st = Sync.status(this);
            Toast.makeText(this, st.startsWith("Error") ? st : "Sync is working", Toast.LENGTH_LONG).show();
            reload();
        }));
    }

    private void pickInterval() {
        String[] labels = {"2 hours", "2 h 30 min", "3 hours", "4 hours"};
        builder().setTitle("Remind me every")
                .setItems(labels, (dlg, which) -> {
                    Reminder.setIntervalMin(this, Reminder.INTERVAL_CHOICES[which]);
                    afterChange();
                })
                .show();
    }

    private void pickQuiet() {
        String[] labels = {"Off", "10 PM – 6 AM", "9 PM – 7 AM", "11 PM – 5 AM"};
        builder().setTitle("Quiet hours (vibrate only)")
                .setItems(labels, (dlg, which) -> {
                    Reminder.setQuiet(this, Reminder.QUIET_CHOICES[which][0],
                            Reminder.QUIET_CHOICES[which][1]);
                    Toast.makeText(this, "Quiet hours: " + Reminder.quietLabel(this),
                            Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void pickTheme() {
        String[] labels = {"Match phone", "Light", "Dark"};
        builder().setTitle("Theme")
                .setItems(labels, (dlg, which) -> {
                    settings().edit().putInt(KEY_THEME, which).apply();
                    recreate();
                })
                .show();
    }

    // ---------------------------------------------------------------- share / restore

    private void shareLog() {
        List<Store.Feed> feeds = Store.feeds(this);
        if (feeds.isEmpty()) {
            Toast.makeText(this, "No feeds to share yet", Toast.LENGTH_SHORT).show();
            return;
        }
        StringBuilder sb = new StringBuilder("Feed Log (date time, ml)\n");
        for (Store.Feed f : feeds) sb.append(Store.csvLine(f)).append('\n');
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(send, "Share feed log"));
    }

    /** Copy a shared log, then use this to put the feeds back, for example after reinstalling. */
    private void restoreFromClipboard() {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = cm.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0 || clip.getItemAt(0).getText() == null) {
            Toast.makeText(this, "Copy a shared feed log first", Toast.LENGTH_SHORT).show();
            return;
        }
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        List<Store.Feed> found = new ArrayList<>();
        for (String line : clip.getItemAt(0).getText().toString().split("\n")) {
            String[] p = line.trim().split(",");
            if (p.length == 0) continue;
            try {
                long t = fmt.parse(p[0].trim()).getTime();
                int ml = 0;
                if (p.length > 1 && !p[1].trim().isEmpty()) ml = Integer.parseInt(p[1].trim());
                found.add(new Store.Feed(t, ml));
            } catch (ParseException | NumberFormatException ignored) {
                // Not a feed line, for example the title line.
            }
        }
        int added = Store.merge(this, found);
        Toast.makeText(this, added == 0 ? "Nothing new to restore"
                : "Restored " + added + (added == 1 ? " feed" : " feeds"), Toast.LENGTH_SHORT).show();
        afterChange();
    }

    // ---------------------------------------------------------------- list

    private void afterChange() {
        StampWidget.refreshAll(this);
        Reminder.reschedule(this);
        reload();
    }

    private void reload() {
        List<Store.Feed> feeds = Store.feeds(this);
        rows.clear();

        // Group by day, newest day first and newest feed first inside each day.
        Map<Long, List<Integer>> days = new LinkedHashMap<>();
        for (int i = feeds.size() - 1; i >= 0; i--) {
            long day = Store.startOfDay(feeds.get(i).time);
            List<Integer> g = days.get(day);
            if (g == null) {
                g = new ArrayList<>();
                days.put(day, g);
            }
            g.add(i);
        }
        for (Map.Entry<Long, List<Integer>> e : days.entrySet()) {
            List<Integer> g = e.getValue();
            int total = 0;
            long newest = feeds.get(g.get(0)).time;
            long oldest = feeds.get(g.get(g.size() - 1)).time;
            for (int i : g) total += feeds.get(i).ml;

            StringBuilder h = new StringBuilder(Store.dayLabel(newest));
            h.append("  ·  ").append(g.size()).append(g.size() == 1 ? " feed" : " feeds");
            if (total > 0) h.append("  ·  ").append(total).append(" ml");
            if (g.size() >= 2) {
                h.append("  ·  avg gap ").append(Store.dur((newest - oldest) / (g.size() - 1)));
            }
            rows.add(new Row(h.toString(), -1, true));

            for (int i : g) {
                Store.Feed f = feeds.get(i);
                rows.add(new Row(Store.time(f.time) + (f.ml > 0 ? "  ·  " + f.ml + " ml" : ""),
                        i, false));
            }
        }
        adapter.notifyDataSetChanged();

        long startToday = Store.startOfDay(System.currentTimeMillis());
        int todayN = 0, todayMl = 0;
        for (Store.Feed f : feeds) {
            if (f.time >= startToday) {
                todayN++;
                todayMl += f.ml;
            }
        }
        count.setText(feeds.isEmpty() ? "No feeds logged yet"
                : "Today: " + todayN + (todayN == 1 ? " feed" : " feeds")
                + (todayMl > 0 ? "  ·  " + todayMl + " ml" : ""));
    }

    // ---------------------------------------------------------------- look and feel

    private SharedPreferences settings() {
        return getSharedPreferences(SETTINGS, Context.MODE_PRIVATE);
    }

    private boolean isDark() {
        int t = settings().getInt(KEY_THEME, 0);
        if (t == 2) return true;
        if (t == 1) return false;
        return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    private String themeLabel() {
        int t = settings().getInt(KEY_THEME, 0);
        return t == 1 ? "Light" : t == 2 ? "Dark" : "Match phone";
    }

    private int dialogTheme() {
        return dark ? AlertDialog.THEME_DEVICE_DEFAULT_DARK : AlertDialog.THEME_DEVICE_DEFAULT_LIGHT;
    }

    private AlertDialog.Builder builder() {
        return new AlertDialog.Builder(this, dialogTheme());
    }

    private Button pill(String text, int color, int textColor, float d, int sp) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(sp);
        b.setTextColor(textColor);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(24 * d);
        b.setBackground(shape);
        return b;
    }

    private LinearLayout.LayoutParams rowParams(float d) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, (int) (8 * d));
        return lp;
    }
}
