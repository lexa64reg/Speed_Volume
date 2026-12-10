package ru.speedvolume.core;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;
import ru.speedvolume.core.VolumeWriteStrategy.Method;

/** Simulates API acceptance separately from the controller's actual volume observations. */
public class VolumeWriteStrategyTest {
    @Test public void backgroundDirectApiBlockStillAllowsExactSessionSteps() {
        Controller controller = new Controller(true, true, true, false);
        controller.background = true;
        controller.run(0, 8_000, 60);
        assertEquals(60, controller.current);
        assertEquals(10, controller.strategy.requests(Method.MEDIA_SESSION, true));
        assertEquals(10, controller.strategy.confirmations(Method.MEDIA_SESSION, true));
        assertEquals(0, controller.strategy.requests(Method.AUDIO_MANAGER, false));
        assertOnePercentCommands(controller.commands);
    }

    @Test public void unavailableSessionApiFallsBackToExactManagerAndKeepsIt() {
        Controller controller = new Controller(false, false, true, true);
        controller.run(0, 14_000, 55);
        assertEquals(55, controller.current);
        assertEquals(1, controller.strategy.rejections(Method.MEDIA_SESSION, false));
        assertEquals(5, controller.strategy.confirmations(Method.AUDIO_MANAGER, false));
        assertEquals(Method.AUDIO_MANAGER, controller.strategy.selected());
        assertOnePercentCommands(controller.commands);
    }

    @Test public void methodLearnedInForegroundIsRecheckedAfterMovingToBackground() {
        Controller controller = new Controller(false, true, true, false);
        controller.run(0, 12_000, 55);
        assertEquals(55, controller.current);
        assertEquals(Method.AUDIO_MANAGER, controller.strategy.selected());
        controller.background = true;
        controller.run(12_500, 25_000, 60);
        assertEquals(60, controller.current);
        assertEquals(1, controller.strategy.rejections(Method.AUDIO_MANAGER, true));
        assertEquals(5, controller.strategy.confirmations(Method.MEDIA_SESSION, true));
        assertEquals(Method.MEDIA_SESSION, controller.strategy.selected());
        assertOnePercentCommands(controller.commands);
    }

    @Test public void twoBlockedApisDoNotClaimSuccessOrMakeCoarseCommands() {
        Controller controller = new Controller(false, false, false, false);
        controller.background = true;
        controller.run(0, 30_000, 90);
        assertEquals(50, controller.current);
        assertEquals(0, controller.strategy.confirmations(Method.MEDIA_SESSION, false));
        assertEquals(0, controller.strategy.confirmations(Method.AUDIO_MANAGER, false));
        assertTrue(controller.commands.size() <= 5);
        assertTrue(controller.ramp.unconfirmedWrites() > 0);
        for (int i = 0; i < controller.commands.size(); i++) {
            assertEquals(51, controller.commands.get(i).requested);
            assertEquals(i % 2 == 0 ? Method.MEDIA_SESSION : Method.AUDIO_MANAGER,
                    controller.commands.get(i).method);
        }
    }

    @Test public void confirmationCountersUseRequestContextWhenFocusChanges() {
        Controller controller = new Controller(true, true, true, true);
        controller.tick(2_000, 52);
        controller.background = true;
        controller.tick(2_500, 52);
        controller.tick(3_000, 52);
        assertEquals(2, controller.strategy.confirmations(Method.MEDIA_SESSION, false));
        assertEquals(1, controller.strategy.confirmations(Method.MEDIA_SESSION, true));
    }

    @Test public void thrownWriteFailureSelectsTheOtherAbsoluteMethodWithoutFalseAcknowledgement() {
        VolumeWriteStrategy strategy = new VolumeWriteStrategy();
        VolumeRamp ramp = new VolumeRamp(50, false);
        ramp.next(2_000, 50, false, 90, true, 500, 500);
        assertEquals(Method.MEDIA_SESSION, strategy.requested(true));
        ramp.writeFailed(50, 2_000);
        strategy.rejected();
        strategy.rejected(); // A duplicate notification cannot double-count or toggle back.
        assertEquals(1, strategy.rejections(Method.MEDIA_SESSION, true));
        assertEquals(0, strategy.confirmations(Method.MEDIA_SESSION, false));
        assertEquals(-1, ramp.next(11_999, 50, false, 90, true, 500, 500));
        assertEquals(51, ramp.next(12_000, 50, false, 90, true, 500, 500));
        assertEquals(Method.AUDIO_MANAGER, strategy.requested(true));
    }

    @Test public void manualMuteWhileCommandIsPendingDoesNotTriggerFallbackOrUnmute() {
        Controller controller = new Controller(false, false, false, false);
        controller.tick(2_000, 90);
        controller.current = 0;
        controller.run(2_500, 60_000, 90);
        assertEquals(0, controller.current);
        assertTrue(controller.ramp.userMuted());
        assertEquals(1, controller.commands.size());
    }

    private static void assertOnePercentCommands(List<Command> commands) {
        for (Command command : commands) assertEquals(1, Math.abs(command.requested - command.before));
    }

    private static final class Command {
        final int before;
        final int requested;
        final Method method;
        Command(int before, int requested, Method method) {
            this.before = before;
            this.requested = requested;
            this.method = method;
        }
    }

    private static final class Controller {
        final VolumeRamp ramp = new VolumeRamp(50, false);
        final VolumeWriteStrategy strategy = new VolumeWriteStrategy();
        final List<Command> commands = new ArrayList<>();
        final boolean sessionForeground;
        final boolean sessionBackground;
        final boolean managerForeground;
        final boolean managerBackground;
        int current = 50;
        boolean background;

        Controller(boolean sessionForeground, boolean sessionBackground, boolean managerForeground, boolean managerBackground) {
            this.sessionForeground = sessionForeground;
            this.sessionBackground = sessionBackground;
            this.managerForeground = managerForeground;
            this.managerBackground = managerBackground;
        }

        void run(long first, long last, int target) {
            for (long time = first; time <= last; time += 500) tick(time, target);
        }

        void tick(long time, int target) {
            int confirmed = ramp.appliedWrites();
            int rejected = ramp.rejectedWrites();
            int next = ramp.next(time, current, current == 0, target, true, 500, 500);
            if (ramp.appliedWrites() > confirmed) strategy.confirmed();
            if (ramp.rejectedWrites() > rejected) strategy.rejected();
            if (next < 0) return;
            Method method = strategy.requested(background);
            commands.add(new Command(current, next, method));
            boolean applies = method == Method.MEDIA_SESSION
                    ? (background ? sessionBackground : sessionForeground)
                    : (background ? managerBackground : managerForeground);
            if (applies) current = next;
        }
    }
}
