package gr.autoscroll.app;

import android.app.Application;

/** Κρατάει το τελευταίο σφάλμα που έριξε την εφαρμογή ή την υπηρεσία, για να φαίνεται μέσα στην εφαρμογή. */
public class App extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                Limits.saveCrash(App.this, e);
                if (prev != null) prev.uncaughtException(t, e);
            }
        });
    }
}
