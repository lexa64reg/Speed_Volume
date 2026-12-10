package ru.speedvolume.core;

/** Public, idempotent activity entry points for automation apps. */
public enum AutomationCommand {
    NONE, START, STOP;

    public static final String ACTION_START = "ru.speedvolume.START";
    public static final String ACTION_STOP = "ru.speedvolume.STOP";
    private static final String ACTION_MAIN = "android.intent.action.MAIN";

    public static AutomationCommand from(String action, String component) {
        if ("ru.speedvolume.StartAutomationActivity".equals(component)) {
            return action == null || ACTION_MAIN.equals(action) || ACTION_START.equals(action) ? START : NONE;
        }
        if ("ru.speedvolume.StopAutomationActivity".equals(component)) {
            return action == null || ACTION_MAIN.equals(action) || ACTION_STOP.equals(action) ? STOP : NONE;
        }
        if ("ru.speedvolume.AutomationControlActivity".equals(component)) {
            if (ACTION_START.equals(action)) return START;
            if (ACTION_STOP.equals(action)) return STOP;
        }
        return NONE;
    }
}
