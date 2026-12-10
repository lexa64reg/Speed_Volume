package ru.speedvolume.core;

import org.junit.Test;
import static org.junit.Assert.*;

public class AutomationCommandTest {
    @Test public void startActivityAcceptsExplicitAction() {
        assertEquals(AutomationCommand.START, AutomationCommand.from("ru.speedvolume.START", "ru.speedvolume.StartAutomationActivity"));
    }
    @Test public void stopActivityAcceptsExplicitAction() {
        assertEquals(AutomationCommand.STOP, AutomationCommand.from("ru.speedvolume.STOP", "ru.speedvolume.StopAutomationActivity"));
    }
    @Test public void activityPickerMainActionsWorkForBothAliases() {
        assertEquals(AutomationCommand.START, AutomationCommand.from("android.intent.action.MAIN", "ru.speedvolume.StartAutomationActivity"));
        assertEquals(AutomationCommand.STOP, AutomationCommand.from("android.intent.action.MAIN", "ru.speedvolume.StopAutomationActivity"));
    }
    @Test public void componentOnlyIntentsWorkForBothAliases() {
        assertEquals(AutomationCommand.START, AutomationCommand.from(null, "ru.speedvolume.StartAutomationActivity"));
        assertEquals(AutomationCommand.STOP, AutomationCommand.from(null, "ru.speedvolume.StopAutomationActivity"));
    }
    @Test public void contradictoryActionDoesNotTurnStartIntoStopOrStopIntoStart() {
        assertEquals(AutomationCommand.NONE, AutomationCommand.from("ru.speedvolume.STOP", "ru.speedvolume.StartAutomationActivity"));
        assertEquals(AutomationCommand.NONE, AutomationCommand.from("ru.speedvolume.START", "ru.speedvolume.StopAutomationActivity"));
    }
    @Test public void unknownActionsAndComponentsDoNothing() {
        assertEquals(AutomationCommand.NONE, AutomationCommand.from("unknown", "ru.speedvolume.StartAutomationActivity"));
        assertEquals(AutomationCommand.NONE, AutomationCommand.from("ru.speedvolume.START", "other.package.Activity"));
        assertEquals(AutomationCommand.NONE, AutomationCommand.from(null, null));
    }
    @Test public void internalControlActivityNeedsAnExplicitCommand() {
        assertEquals(AutomationCommand.START, AutomationCommand.from("ru.speedvolume.START", "ru.speedvolume.AutomationControlActivity"));
        assertEquals(AutomationCommand.STOP, AutomationCommand.from("ru.speedvolume.STOP", "ru.speedvolume.AutomationControlActivity"));
        assertEquals(AutomationCommand.NONE, AutomationCommand.from(null, "ru.speedvolume.AutomationControlActivity"));
    }
}
