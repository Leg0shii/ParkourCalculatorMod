package de.legoshi.parkourcalc.core.route;

import de.legoshi.parkourcalc.core.route.model.Sines;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class RouteNativeTest {

    @Test
    public void onlySixtyFourBitWindowsAndLinuxHaveACompiledSearch() {
        assertEquals("route-search-windows.dll", RouteNative.name("Windows 11", "amd64"));
        assertEquals("route-search-linux.so", RouteNative.name("Linux", "x86_64"));
        assertNull(RouteNative.name("Mac OS X", "aarch64"));
        assertNull(RouteNative.name("Mac OS X", "x86_64"));
        assertNull(RouteNative.name("Windows 11", "x86"));
        assertNull(RouteNative.name("Windows 11", "aarch64"));
    }

    @Test
    public void aFileIsKnownByItsBytesAndItsLength() throws IOException {
        File file = File.createTempFile("route-native", null);
        try {
            Files.write(file.toPath(), "123456789".getBytes(StandardCharsets.US_ASCII));
            assertEquals("cbf43926-9", RouteNative.mark(file));
        } finally {
            Files.delete(file.toPath());
        }
    }

    @Test
    public void aJarWithoutTheLibrarySearchesWithJava() {
        assertNull(RouteNative.program());
    }

    @Test
    public void everyJavaFillsTheSameSineTables() {
        assertEquals(2979371400L, Sines.mark());
    }
}
