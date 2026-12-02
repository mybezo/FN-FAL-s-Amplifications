package ne.fnfal113.fnamplifications.utils;

import java.lang.reflect.Method;
import java.util.logging.Level;
import javax.annotation.Nonnull;

/**
 * Connects the machines to the machine speed service of the Slimefun fork ({@code machine-speed.yml},
 * {@code /sf tick speed}). It is looked up with reflection because FN Amplifications is compiled against the plain Slimefun
 * API: on a Slimefun without that service every method returns the value it was given and nothing changes.
 *
 * <p>Only durations and energy are scaled, the items of the machines are never touched.</p>
 */
public final class SpeedHook {

  private static final String SLIMEFUN = "io.github.thebusybiscuit.slimefun4.implementation.Slimefun";

  private static volatile boolean unavailable = false;
  private static volatile Object service;
  private static Method getTicks;
  private static Method getSpeed;
  private static Method registerMachine;

  private SpeedHook() {
  }

  private static Object service() {
    if (unavailable) {
      return null;
    }
    Object current = service;
    if (current != null) {
      return current;
    }
    try {
      Object found = Class.forName(SLIMEFUN).getMethod("getMachineSpeedService").invoke(null);
      Class<?> type = found.getClass();
      getTicks = type.getMethod("getTicks", String.class, int.class);
      getSpeed = type.getMethod("getSpeed", String.class);
      registerMachine = type.getMethod("registerMachine", String.class);
      service = found;
      return found;
    } catch (NoSuchMethodException | ClassNotFoundException e) {
      // a Slimefun without the machine speed service
      unavailable = true;
    } catch (ReflectiveOperationException | RuntimeException e) {
      // Slimefun is not ready yet, try again later
    }
    return null;
  }

  private static void disable(@Nonnull Throwable t) {
    unavailable = true;
    service = null;
    java.util.logging.Logger.getLogger("FNAmplifications").log(Level.WARNING, "The machine speed service failed, disabling it", t);
  }

  /**
   * Registers a machine so that it appears in machine-speed.yml.
   */
  public static void register(@Nonnull String id) {
    Object s = service();
    if (s == null) {
      return;
    }
    try {
      registerMachine.invoke(s, id);
    } catch (ReflectiveOperationException | RuntimeException e) {
      disable(e);
    }
  }

  /**
   * @param baseTicks the duration of the operation without any speed change
   * @return the duration after the speed multiplier and the automatic factor, at least 1 (or baseTicks if the
   *     speed is not changed)
   */
  public static int ticks(@Nonnull String id, int baseTicks) {
    Object s = service();
    if (s == null || baseTicks <= 0) {
      return baseTicks;
    }
    try {
      return (int) getTicks.invoke(s, id, baseTicks);
    } catch (ReflectiveOperationException | RuntimeException e) {
      disable(e);
      return baseTicks;
    }
  }

  /**
   * @return the speed of the machine, 1 if it is not changed
   */
  public static double speed(@Nonnull String id) {
    Object s = service();
    if (s == null) {
      return 1.0;
    }
    try {
      double speed = (double) getSpeed.invoke(s, id);
      return speed > 0 ? speed : 1.0;
    } catch (ReflectiveOperationException | RuntimeException e) {
      disable(e);
      return 1.0;
    }
  }

  /**
   * Scales the energy taken per tick so that the total energy of an operation stays the same
   * when the operation is faster or slower.
   *
   * @param capacity the capacity of the machine, the energy per tick never exceeds it (ignored if 0 or less)
   */
  public static int scaleEnergy(@Nonnull String id, int energy, int capacity) {
    double speed = speed(id);
    if (speed == 1.0 || energy <= 0) {
      return energy;
    }
    long scaled = Math.max(1, Math.round(energy * speed));
    if (capacity > 0) {
      scaled = Math.min(scaled, capacity);
    }
    return (int) Math.min(Integer.MAX_VALUE, scaled);
  }
}
