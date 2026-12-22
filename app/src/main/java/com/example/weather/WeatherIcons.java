package com.example.weather;

import android.content.Context;

/** WMO code -> HTC icon number -> drawable. */
public final class WeatherIcons {
    private WeatherIcons() {}

    public static int iconNumber(int wmo, boolean day) {
        if (wmo == 0) return day ? 1 : 33;
        if (wmo == 1) return day ? 2 : 34;
        if (wmo == 2) return day ? 3 : 35;
        if (wmo == 45 || wmo == 48) return 11;
        if (wmo >= 51 && wmo <= 57) return day ? 12 : 39;
        if (wmo == 66 || wmo == 67) return 26;
        if (wmo >= 61 && wmo <= 65) return day ? 18 : 40;
        if (wmo >= 71 && wmo <= 77) return day ? 22 : 44;
        if (wmo >= 80 && wmo <= 82) return day ? 13 : 40;
        if (wmo == 85 || wmo == 86) return day ? 23 : 43;
        if (wmo >= 95) return day ? 15 : 42;
        return 7;
    }

    public static int drawableId(Context c, int wmo, boolean day) {
        String name = String.format(java.util.Locale.ROOT, "htc_wx_%02d", iconNumber(wmo, day));
        return c.getResources().getIdentifier(name, "drawable", c.getPackageName());
    }
}
