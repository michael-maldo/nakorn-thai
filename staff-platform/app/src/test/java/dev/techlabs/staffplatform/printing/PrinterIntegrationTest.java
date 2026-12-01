package dev.techlabs.staffplatform.printing;

import dev.techlabs.staffplatform.printing.model.PrinterProfile;
import dev.techlabs.staffplatform.printing.data.PrinterConfigurationRepository;
import dev.techlabs.staffplatform.printing.connection.PrinterConnection;
import dev.techlabs.staffplatform.printing.diagnostics.PrinterDiagnostics;
import dev.techlabs.staffplatform.printing.driver.PrinterDriverRegistry;
import dev.techlabs.staffplatform.printing.driver.EscPosPrinterDriver;
import java.io.IOException;
import dev.techlabs.staffplatform.printing.auth.TestPrinterAuthorization;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import static org.junit.Assert.*;

/** All transports here are fakes. These tests never contact a printer. */
public class PrinterIntegrationTest {
    private static PrinterProfile profile() {
        PrinterProfile p = new PrinterProfile();
        p.name = "Kitchen";
        p.endpoint = "192.0.2.10";
        return p;
    }
    private static final class MemoryStore implements PrinterConfigurationRepository.Store {
        String json = "{\"schemaVersion\":1,\"profiles\":[]}";
        boolean writable = true;
        public String read() { return json; }
        public boolean write(String value) { if (!writable) return false; json = value; return true; }
    }

    @Test public void profilesPersistAllConfigurationAndDiagnostics() {
        MemoryStore store = new MemoryStore();
        PrinterProfile a = profile(), b = profile();
        a.driver = "escpos"; a.compatibilityConfirmed = true;
        a.paperWidth = 80; a.assignment = "FOH"; a.docketFormat = "DETAILED_ONLINE";
        a.lastDiagnostic = "Transport reachable"; a.diagnosticAt = 1234;
        b.name = "Bluetooth"; b.type = "CLASSIC"; b.endpoint = "AA:BB:CC:DD:EE:FF";
        new PrinterConfigurationRepository(store, new TestPrinterAuthorization(true)).save(Arrays.asList(a, b));
        List<PrinterProfile> loaded = new PrinterConfigurationRepository(store, new TestPrinterAuthorization(true)).load();
        assertEquals(2, loaded.size());
        PrinterProfile restored = loaded.get(0);
        assertEquals(a.id, restored.id); assertEquals(80, restored.paperWidth);
        assertEquals("FOH", restored.assignment); assertEquals("DETAILED_ONLINE", restored.docketFormat);
        assertTrue(restored.compatibilityConfirmed); assertEquals(1234, restored.diagnosticAt);
        assertEquals(a.lastDiagnostic, restored.lastDiagnostic);
        assertEquals(b.endpoint, loaded.get(1).endpoint);
        restored.name = "Detached";
        assertEquals("Kitchen", new PrinterConfigurationRepository(store, new TestPrinterAuthorization(true)).load().get(0).name);
    }

    @Test public void pickupLayoutPersistsWithoutChangingExistingDefault() {
        MemoryStore store = new MemoryStore();
        PrinterProfile pickup=profile(), existing=profile();
        pickup.docketFormat="DETAILED_PICKUP"; pickup.tmM30iiTypographyConfirmed=true;
        PrinterConfigurationRepository repo=new PrinterConfigurationRepository(store,new TestPrinterAuthorization(true));
        repo.save(Arrays.asList(pickup,existing));
        List<PrinterProfile> loaded=new PrinterConfigurationRepository(store,new TestPrinterAuthorization(true)).load();
        assertEquals("DETAILED_PICKUP",loaded.get(0).docketFormat);
        assertTrue(loaded.get(0).tmM30iiTypographyConfirmed);
        assertEquals("KITCHEN",loaded.get(1).docketFormat);
        assertFalse(loaded.get(1).tmM30iiTypographyConfirmed);
    }

    @Test public void savingKnownProfileRetainsUnsupportedAndMalformedEntries() {
        MemoryStore store = new MemoryStore();
        PrinterConfigurationRepository repo = new PrinterConfigurationRepository(store, new TestPrinterAuthorization(true));
        PrinterProfile known = profile();
        repo.save(Collections.singletonList(known));
        var root = com.google.gson.JsonParser.parseString(store.json).getAsJsonObject();
        var unsupported = new com.google.gson.Gson().toJsonTree(profile()).getAsJsonObject();
        unsupported.addProperty("docketFormat", "FUTURE_LAYOUT");
        root.getAsJsonArray("profiles").add(unsupported);
        root.getAsJsonArray("profiles").add("malformed");
        store.json = root.toString();
        var profiles = repo.load();
        assertEquals(1, profiles.size());
        profiles.get(0).port = 9101;
        repo.save(profiles);
        var saved = com.google.gson.JsonParser.parseString(store.json).getAsJsonObject().getAsJsonArray("profiles");
        assertEquals(unsupported, saved.get(1));
        assertEquals("malformed", saved.get(2).getAsString());
        assertEquals(9101, repo.load().get(0).port);
    }

    @Test public void malformedAndFutureConfigurationCannotBeOverwritten() {
        for (String invalid : Arrays.asList("broken", "{\"schemaVersion\":2,\"profiles\":[]}")) {
            MemoryStore store = new MemoryStore(); store.json = invalid;
            PrinterConfigurationRepository repo = new PrinterConfigurationRepository(store, new TestPrinterAuthorization(true));
            assertTrue(repo.load().isEmpty());
            assertThrows(IllegalStateException.class, () -> repo.save(Collections.singletonList(profile())));
            assertEquals(invalid, store.json);
        }
    }

    @Test public void validatesEndpointsAndRejectsFailedPersistenceAndDuplicateIds() {
        PrinterProfile p = profile();
        for (String host : Arrays.asList("printer.local", "192.168.1.10", "2001:db8::1"))
            PrinterProfile.validateEndpoint(host, 9100);
        for (String host : Arrays.asList("http://printer", "user@printer", "999.1.1.1", "bad/name"))
            assertThrows(IllegalArgumentException.class, () -> PrinterProfile.validateEndpoint(host, 9100));
        PrinterConfigurationRepository repo = new PrinterConfigurationRepository(new MemoryStore(), new TestPrinterAuthorization(true));
        assertThrows(IllegalArgumentException.class, () -> repo.save(Arrays.asList(p, p.copy())));
        MemoryStore failed = new MemoryStore(); failed.writable = false;
        assertThrows(IllegalStateException.class,
                () -> new PrinterConfigurationRepository(failed, new TestPrinterAuthorization(true)).save(Collections.singletonList(p)));
    }

    @Test public void explicitCompatibilityRequiredAndBlePrintingUnsupported() {
        PrinterProfile p = profile(); p.driver = "escpos";
        EscPosPrinterDriver driver = new EscPosPrinterDriver();
        assertFalse(driver.canPrint(p));
        assertThrows(IllegalArgumentException.class, () -> driver.testDocket(p, Instant.EPOCH));
        p.compatibilityConfirmed = true; assertTrue(driver.canPrint(p));
        p.type = "BLE"; p.endpoint = "AA:BB:CC:DD:EE:FF";
        assertFalse(driver.canPrint(p));
        assertThrows(IllegalArgumentException.class, () -> driver.testDocket(p, Instant.EPOCH));
        assertFalse(new PrinterDriverRegistry().get("unknown-driver").canPrint(p));
    }

    @Test public void testDocketUsesTimezoneAsciiAndWidthWithoutControlCommands() {
        PrinterProfile p = profile(); p.driver = "escpos"; p.compatibilityConfirmed = true;
        p.name = "Kitchen \u001b Thai \u0e01";
        for (int width : new int[]{58, 80}) {
            p.paperWidth = width;
            byte[] bytes = new EscPosPrinterDriver().testDocket(p, Instant.parse("2026-01-01T00:00:00Z"));
            String text = new String(bytes, StandardCharsets.US_ASCII);
            assertTrue(text.contains("2026-01-01 11:00:00"));
            assertTrue(text.contains("PRINTER TEST"));
            for (byte value : bytes) assertTrue(value == 10 || value >= 32 && value <= 126);
            for (String line : text.split("\n")) assertTrue(line.length() <= (width == 80 ? 48 : 32));
        }
    }

    @Test public void connectionTestSendsNoBytesAndClosesTransport() {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        AtomicInteger sends = new AtomicInteger(), closes = new AtomicInteger();
        AtomicReference<String> result = new AtomicReference<>();
        try {
            PrinterDiagnostics diagnostics = new PrinterDiagnostics(p -> new PrinterConnection() {
                public void send(byte[] bytes) { sends.incrementAndGet(); }
                public void close() { closes.incrementAndGet(); }
            }, Runnable::run, timer, 8000, new TestPrinterAuthorization(true));
            assertTrue(diagnostics.run(profile(), false, () -> true,
                    s -> fail("Connection test must not transmit"), result::set));
            assertEquals(0, sends.get()); assertEquals(1, closes.get());
            assertTrue(result.get().startsWith("Transport reachable"));
            assertFalse(diagnostics.busy());
        } finally { timer.shutdownNow(); }
    }

    @Test public void printSendsExactlyOnceAndUncertainFailuresNeverRetry() {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        try {
            for (boolean failWrite : new boolean[]{false, true}) {
                AtomicInteger sends = new AtomicInteger(), journal = new AtomicInteger();
                AtomicReference<String> result = new AtomicReference<>();
                PrinterDiagnostics diagnostics = new PrinterDiagnostics(p -> new PrinterConnection() {
                    public void send(byte[] bytes) throws IOException {
                        assertEquals(1, journal.get());
                        sends.incrementAndGet(); assertTrue(bytes.length > 0);
                        if (failWrite) throw new IOException("partial write");
                    }
                    public void close() {}
                }, Runnable::run, timer, 8000, new TestPrinterAuthorization(true));
                PrinterProfile p = profile(); p.driver = "escpos"; p.compatibilityConfirmed = true;
                diagnostics.run(p, true, () -> true, s -> journal.incrementAndGet(), result::set);
                assertEquals(1, sends.get());
                assertTrue(result.get().startsWith(failWrite ? "Uncertain transmission" : "Sent to printer"));
            }
        } finally { timer.shutdownNow(); }
    }

    @Test public void cancellationAndFailedDiagnosticJournalPreventTransmission() {
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        AtomicInteger sends = new AtomicInteger();
        AtomicReference<String> result = new AtomicReference<>();
        try {
            AtomicBoolean allowed = new AtomicBoolean(true);
            PrinterDiagnostics diagnostics = new PrinterDiagnostics(p -> {
                allowed.set(false);
                return new PrinterConnection() {
                    public void send(byte[] b) { sends.incrementAndGet(); }
                    public void close() {}
                };
            }, Runnable::run, timer, 8000, new TestPrinterAuthorization(true));
            PrinterProfile p = profile(); p.driver = "escpos"; p.compatibilityConfirmed = true;
            diagnostics.run(p, true, allowed::get, s -> {}, result::set);
            assertEquals(0, sends.get()); assertTrue(result.get().contains("cancelled"));
            PrinterDiagnostics failedJournal = new PrinterDiagnostics(x -> new PrinterConnection() {
                public void send(byte[] b) { sends.incrementAndGet(); }
                public void close() {}
            }, Runnable::run, timer, 8000, new TestPrinterAuthorization(true));
            failedJournal.run(p, true, () -> true, s -> { throw new IllegalStateException("Disk full"); }, result::set);
            assertEquals(0, sends.get()); assertEquals("Disk full", result.get());
        } finally { timer.shutdownNow(); }
    }

    @Test public void blockedWriteHasDeadlineAndRejectsDuplicateRequests() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
        CountDownLatch writing = new CountDownLatch(1), closed = new CountDownLatch(1), done = new CountDownLatch(1);
        AtomicInteger sends = new AtomicInteger();
        AtomicReference<String> result = new AtomicReference<>();
        try {
            PrinterDiagnostics diagnostics = new PrinterDiagnostics(p -> new PrinterConnection() {
                public void send(byte[] b) throws IOException {
                    sends.incrementAndGet(); writing.countDown();
                    try { if (!closed.await(3, TimeUnit.SECONDS)) throw new IOException("Deadline failed"); }
                    catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                    throw new IOException("Closed during write");
                }
                public void close() { closed.countDown(); }
            }, worker, timer, 150, new TestPrinterAuthorization(true));
            PrinterProfile p = profile(); p.driver = "escpos"; p.compatibilityConfirmed = true;
            assertTrue(diagnostics.run(p, true, () -> true, s -> {}, s -> { result.set(s); done.countDown(); }));
            assertTrue(writing.await(2, TimeUnit.SECONDS));
            assertFalse(diagnostics.run(p, true, () -> true, s -> {}, s -> fail("Duplicate accepted")));
            assertTrue(done.await(3, TimeUnit.SECONDS)); assertEquals(1, sends.get());
            assertTrue(result.get().startsWith("Uncertain transmission"));
        } finally { worker.shutdownNow(); timer.shutdownNow(); }
    }
}
