package org.crpth.cake.launcher;

/**
 * 配布する cake コマンドの入口。Java の版を確かめてから、処理系（MainKt）を呼ぶ。
 * 処理系のクラスは古い Java では読めないので、このクラスだけを Java 8 向けにコンパイルして別の jar に入れる
 */
public final class Launcher {
    private static final int REQUIRED = 24;

    public static void main(String[] args) throws Throwable {
        String version = System.getProperty("java.specification.version");
        int major = Integer.parseInt(version.startsWith("1.") ? version.substring(2) : version);
        if (major < REQUIRED) {
            System.err.println("Cake を動かすには Java " + REQUIRED + " 以上が必要です（今の Java: " + version + "、場所: " + System.getProperty("java.home") + "）");
            System.err.println("新しい Java を https://adoptium.net/ などから入れて、JAVA_HOME にその場所を設定してください");
            System.exit(1);
        }
        try {
            Class.forName("org.crpth.cake.MainKt").getMethod("main", String[].class).invoke(null, (Object) args);
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause();
        }
    }
}
