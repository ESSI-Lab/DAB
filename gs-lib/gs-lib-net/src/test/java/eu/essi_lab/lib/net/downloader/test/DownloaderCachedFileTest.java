package eu.essi_lab.lib.net.downloader.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import eu.essi_lab.lib.net.downloader.Downloader;

public class DownloaderCachedFileTest {

    @Test
    public void freshFileIsNotDownloadedAgainTest() throws Exception {

	String url = "http://example.com/" + UUID.randomUUID();
	AtomicInteger calls = new AtomicInteger();

	Optional<File> first = Downloader.getOrRefreshCachedFile(url, () -> {
	    calls.incrementAndGet();
	    return new ByteArrayInputStream("first".getBytes(StandardCharsets.UTF_8));
	}, TimeUnit.DAYS.toMillis(1), "txt");

	Optional<File> second = Downloader.getOrRefreshCachedFile(url, () -> {
	    calls.incrementAndGet();
	    return new ByteArrayInputStream("second".getBytes(StandardCharsets.UTF_8));
	}, TimeUnit.DAYS.toMillis(1), "txt");

	try {
	    assertEquals(1, calls.get());
	    assertEquals(first.get(), second.get());
	    assertEquals("first", Files.readString(second.get().toPath()));
	} finally {
	    first.get().delete();
	}
    }

    @Test
    public void staleFileIsDownloadedAgainTest() throws Exception {

	String url = "http://example.com/" + UUID.randomUUID();

	Optional<File> first = Downloader.getOrRefreshCachedFile(url, () -> new ByteArrayInputStream("first".getBytes(StandardCharsets.UTF_8)),
		TimeUnit.DAYS.toMillis(1), "txt");

	try {
	    assertTrue(first.get().setLastModified(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(2)));

	    Optional<File> second = Downloader.getOrRefreshCachedFile(url,
		    () -> new ByteArrayInputStream("second".getBytes(StandardCharsets.UTF_8)), TimeUnit.DAYS.toMillis(1), "txt");

	    assertEquals("second", Files.readString(second.get().toPath()));
	} finally {
	    first.get().delete();
	}
    }

    @Test
    public void missingStreamTest() throws Exception {

	String url = "http://example.com/" + UUID.randomUUID();

	assertFalse(Downloader.getOrRefreshCachedFile(url, () -> null, TimeUnit.DAYS.toMillis(1), "txt").isPresent());
    }

    @Test
    public void differentKeysTest() throws Exception {

	// e.g. the same POST endpoint queried for different stations
	String url = "http://example.com/" + UUID.randomUUID();

	Optional<File> a = Downloader.getOrRefreshCachedFile(url + "?code=A", () -> new ByteArrayInputStream("A".getBytes(StandardCharsets.UTF_8)),
		TimeUnit.DAYS.toMillis(1), "txt");
	Optional<File> b = Downloader.getOrRefreshCachedFile(url + "?code=B", () -> new ByteArrayInputStream("B".getBytes(StandardCharsets.UTF_8)),
		TimeUnit.DAYS.toMillis(1), "txt");

	try {
	    assertNotEquals(a.get(), b.get());
	    assertEquals("A", Files.readString(a.get().toPath()));
	    assertEquals("B", Files.readString(b.get().toPath()));
	} finally {
	    a.get().delete();
	    b.get().delete();
	}
    }
}
