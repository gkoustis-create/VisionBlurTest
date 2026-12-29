package gr.gkoustis.faketok;

import android.app.Activity;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

/** Μιμείται την αρχική ροή: αναρτήσεις με διαφορετικό ύψος που κυλάνε ελεύθερα. Γράφει πού σταμάτησε. */
public class Feed extends Activity {
    private static final int[] TALL = {1500, 2300, 1200, 1900};
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ListView l = new ListView(this);
        l.setId(android.R.id.list);
        l.setAdapter(new BaseAdapter() {
            @Override public int getCount() { return 40; }
            @Override public Object getItem(int i) { return i; }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View old, ViewGroup p) {
                LinearLayout c = new LinearLayout(Feed.this);
                c.setOrientation(LinearLayout.VERTICAL);
                TextView t = new TextView(Feed.this);
                t.setId(R.id.row_feed_profile_header);
                t.setText("creator " + i); t.setTextSize(24);
                c.addView(t, new LinearLayout.LayoutParams(-1, 140));
                View v = new View(Feed.this);
                v.setBackgroundColor(0xFF000000 | (i * 0x3A5F77 + 0x446688));
                c.addView(v, new LinearLayout.LayoutParams(-1, TALL[i % 4]));
                return c;
            }
        });
        l.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScroll(AbsListView v, int a, int b, int c) { }
            @Override public void onScrollStateChanged(AbsListView v, int s) {
                if (s != SCROLL_STATE_IDLE) return;
                int n = v.getFirstVisiblePosition(), off = v.getChildAt(0).getTop();
                if (v.getChildCount() > 1 && v.getChildAt(1).getTop() < 300) { n++; off = v.getChildAt(1).getTop(); }
                Log.i("FAKEFEED", "FAKEFEED post " + n + " off " + off);
            }
        });
        setContentView(l);
    }
}
