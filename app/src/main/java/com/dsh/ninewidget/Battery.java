package com.dsh.ninewidget;

import java.util.Locale;

/**
 * 按电池电压反推电量百分比（像手机电量那样），不用九号自己的百分比。
 *
 * 为什么不用九号的百分比：九号上报的百分比和实测电压经常对不上
 * （比如 88.1V 报 54%），因为它的百分比来自 BMS 的库仑计，
 * 而库仑计会随充放电循环漂移。电压是物理量，反而更可信。
 *
 * 两个平台都是三元锂（NCM），单节电压区间相同：
 *   满电 4.20V / 空电 3.20V
 * 区别只在串数：
 *   72V 平台 = 20 串 → 满 84.0V / 空 64.0V
 *   76V 平台 = 21 串 → 满 88.2V / 空 67.2V
 *
 * 换算不是线性：三元锂在 3.6–3.8V 有一段很平的平台区，
 * 线性换算会让中段电量偏低（显示 30% 其实还有 50%）。
 * 所以用分段折线拟合真实放电曲线。
 */
final class Battery {

    /** 72V 平台 = 20 串 */
    static final int PLATFORM_72 = 72;
    /** 76V 平台 = 21 串 */
    static final int PLATFORM_76 = 76;

    static final double CELL_FULL = 4.20;
    static final double CELL_EMPTY = 3.20;

    // ---- 三元锂放电曲线：单节电压 → 电量百分比 ----
    //
    // 取自典型 NCM 电芯的 OCV-SoC 数据，按「电量从高到低」排列。
    // 平台区（3.6–3.8V）特意取密一些，这一段电压变化很小但电量变化很大。
    //
    //   SoC%   单节电压
    //   100    4.200
    //    95    4.080
    //    90    3.980
    //    80    3.890
    //    70    3.820
    //    60    3.770
    //    50    3.720
    //    40    3.660
    //    30    3.600
    //    20    3.520
    //    10    3.420
    //     5    3.330
    //     0    3.200
    private static final double[][] CURVE = {
            {4.200, 100},
            {4.080, 95},
            {3.980, 90},
            {3.890, 80},
            {3.820, 70},
            {3.770, 60},
            {3.720, 50},
            {3.660, 40},
            {3.600, 30},
            {3.520, 20},
            {3.420, 10},
            {3.330, 5},
            {3.200, 0},
    };

    /** 串数：72V → 20，76V → 21 */
    static int seriesCount(int platform) {
        return platform == PLATFORM_76 ? 21 : 20;
    }

    /** 该平台的满电电压 */
    static double fullVoltage(int platform) {
        return seriesCount(platform) * CELL_FULL;
    }

    /** 该平台的空电电压 */
    static double emptyVoltage(int platform) {
        return seriesCount(platform) * CELL_EMPTY;
    }

    static String platformLabel(int platform) {
        if (platform == PLATFORM_76) return "76V 平台（21串）";
        return "72V 平台（20串）";
    }

    /**
     * 电压 → 电量百分比（0–100）。
     *
     * @param volt     整包电压（V）
     * @param platform 72 或 76
     * @return 百分比；电压无效时返回 -1
     */
    static int percent(double volt, int platform) {
        if (volt <= 0 || Double.isNaN(volt) || Double.isInfinite(volt)) return -1;

        int series = seriesCount(platform);
        double cell = volt / series;

        // 超出上下限直接夹紧
        if (cell >= CELL_FULL) return 100;
        if (cell <= CELL_EMPTY) return 0;

        // 分段线性插值
        for (int i = 0; i < CURVE.length - 1; i++) {
            double vHigh = CURVE[i][0];
            double pHigh = CURVE[i][1];
            double vLow = CURVE[i + 1][0];
            double pLow = CURVE[i + 1][1];
            if (cell <= vHigh && cell >= vLow) {
                double ratio = (cell - vLow) / (vHigh - vLow);
                double pct = pLow + ratio * (pHigh - pLow);
                return (int) Math.round(Math.max(0, Math.min(100, pct)));
            }
        }
        return 0;
    }

    /** 从「88.1」这种字符串算百分比，解析失败返回 -1。 */
    static int percentFromString(String voltText, int platform) {
        if (voltText == null) return -1;
        try {
            return percent(Double.parseDouble(voltText.trim()), platform);
        } catch (Exception e) {
            return -1;
        }
    }

    /**
     * 算单节电压，用于设置页显示「当前 4.195V/节」帮助用户判断平台选对没。
     * 解析失败返回 -1。
     */
    static double cellVoltage(String voltText, int platform) {
        if (voltText == null) return -1;
        try {
            double v = Double.parseDouble(voltText.trim());
            if (v <= 0) return -1;
            return v / seriesCount(platform);
        } catch (Exception e) {
            return -1;
        }
    }

    /** 「满 88.2V / 空 67.2V」 */
    static String rangeText(int platform) {
        return String.format(Locale.US, "满 %.1fV / 空 %.1fV",
                fullVoltage(platform), emptyVoltage(platform));
    }

    // ---- 用户选择的平台存在 Store 里 ----

    private static final String KEY = "platform_v";

    /** 读用户选的平台；没设置过默认 76V（21 串）。 */
    static int getPlatform(android.content.Context c) {
        return Store.getInt(c, KEY, PLATFORM_76);
    }

    static void setPlatform(android.content.Context c, int platform) {
        Store.putInt(c, KEY, platform == PLATFORM_72 ? PLATFORM_72 : PLATFORM_76);
    }

    private Battery() {}
}
