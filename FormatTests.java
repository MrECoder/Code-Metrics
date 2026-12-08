import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;

class DateFormatConstantsFormatSafeTest {

    @Test
    void formatSafe_validDate_returnsExpectedFormattedString() throws Exception {
        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"));
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            parser.setTimeZone(TimeZone.getTimeZone("Europe/London"));

            Date input = parser.parse("2026-12-08 11:34:00");
            assertEquals("2026-12-08 11:34:00", DateFormatConstants.formatSafe(input));
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "1969-07-20 01:59:29",
            "2000-01-01 00:00:00",
            "2026-02-28 23:59:59"
    })
    void formatSafe_multipleDates_formatsAccurately(String expected) throws Exception {
        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            parser.setTimeZone(TimeZone.getTimeZone("UTC"));

            Date date = parser.parse(expected);
            assertEquals(expected, DateFormatConstants.formatSafe(date));
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }

    @Test
    void formatSafe_nullDate_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> DateFormatConstants.formatSafe(null));
    }

  @Test
    void formatSafe_concurrentCalls_returnsConsistentFormattedStrings() throws Exception {
        int threadCount = 16;
        int iterationsPerThread = 500;

        TimeZone originalTz = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Europe/London"));
            SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
            parser.setTimeZone(TimeZone.getTimeZone("Europe/London"));

            String expectedText = "2026-06-15 14:30:45";
            Date inputDate = parser.parse(expectedText);

            ExecutorService pool = Executors.newFixedThreadPool(threadCount);
            CountDownLatch ready = new CountDownLatch(threadCount);
            CountDownLatch start = new CountDownLatch(1);

            try {
                List<Future<List<String>>> futures = new ArrayList<>(threadCount);

                for (int t = 0; t < threadCount; t++) {
                    futures.add(pool.submit(() -> {
                        ready.countDown();
                        assertTrue(start.await(5, TimeUnit.SECONDS));

                        List<String> outputs = new ArrayList<>(iterationsPerThread);
                        for (int i = 0; i < iterationsPerThread; i++) {
                            outputs.add(DateFormatConstants.formatSafe(inputDate));
                        }
                        return outputs;
                    }));
                }

                assertTrue(ready.await(5, TimeUnit.SECONDS));
                start.countDown();

                for (Future<List<String>> future : futures) {
                    for (String actual : future.get(15, TimeUnit.SECONDS)) {
                        assertEquals(expectedText, actual);
                    }
                }
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            }
        } finally {
            TimeZone.setDefault(originalTz);
        }
    }
@Test
    void sharedUnsynchronizedFormat_underContention_throwsOrCorruptsOutput() throws Exception {
        SimpleDateFormat sharedSdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        String expectedText = "2026-06-15 14:30:45";
        Date inputDate = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").parse(expectedText);

        int threadCount = 16;
        int iterationsPerThread = 1_500;

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> detectedProblem = new AtomicReference<>();

        try {
            List<Future<?>> futures = new ArrayList<>(threadCount);

            for (int t = 0; t < threadCount; t++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));

                    for (int i = 0; i < iterationsPerThread && detectedProblem.get() == null; i++) {
                        try {
                            String formatted = sharedSdf.format(inputDate);
                            if (!expectedText.equals(formatted)) {
                                detectedProblem.compareAndSet(
                                        null,
                                        new AssertionError("Corrupted format output: " + formatted)
                                );
                                break;
                            }
                        } catch (Throwable ex) {
                            detectedProblem.compareAndSet(null, ex);
                            break;
                        }
                    }
                    return null;
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            for (Future<?> future : futures) {
                future.get(15, TimeUnit.SECONDS);
            }

            assertThrows(
                    Throwable.class,
                    () -> {
                        Throwable problem = detectedProblem.get();
                        if (problem != null) {
                            throw problem;
                        }
                    },
                    "Expected an exception or corrupted formatted string from unsynchronized SimpleDateFormat.format"
            );
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
  
}
