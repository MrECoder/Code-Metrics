import org.junit.jupiter.api.Test;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class UnsynchronizedSimpleDateFormatConcurrencyTest {

    @Test
    void sharedUnsynchronizedParse_underContention_throwsException() throws Exception {
        // Deliberately shared and unsynchronized to reproduce the race
        SimpleDateFormat sharedSdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");
        String input = "2026-06-15 14:30:45";

        int threadCount = 16;
        int iterationsPerThread = 1_000;

        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> firstFailure = new AtomicReference<>();

        try {
            List<Future<?>> futures = new ArrayList<>(threadCount);

            for (int t = 0; t < threadCount; t++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));

                    for (int i = 0; i < iterationsPerThread; i++) {
                        try {
                            Date parsed = sharedSdf.parse(input);
                            assertNotNull(parsed);
                        } catch (Throwable ex) {
                            // Capture the first failure caused by concurrent mutation
                            firstFailure.compareAndSet(null, ex);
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

            // Assert that the unsynchronized shared parse threw an exception under load
            Throwable caught = assertThrows(
                    Throwable.class,
                    () -> {
                        Throwable failure = firstFailure.get();
                        if (failure != null) {
                            throw failure;
                        }
                    },
                    "Expected an exception from concurrent unsynchronized SimpleDateFormat.parse"
            );

            assertTrue(
                    caught instanceof NumberFormatException
                            || caught instanceof ArrayIndexOutOfBoundsException
                            || caught instanceof ParseException,
                    "Unexpected exception type: " + caught
            );
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
