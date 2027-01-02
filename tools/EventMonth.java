import java.time.LocalDate;
import java.time.ZoneId;

/** Bornes du témoin HTTP pour Edge : le JDK et Node peuvent embarquer des tzdb différentes. */
class EventMonth {
    public static void main(String[] args) {
        var zone = ZoneId.of(args[0]);
        var first = LocalDate.now(zone).withDayOfMonth(1);
        System.out.println(first.atStartOfDay(zone).toInstant());
        System.out.println(first.plusMonths(1).atStartOfDay(zone).toInstant());
    }
}
