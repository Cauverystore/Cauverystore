package com.cauverystore.service;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** Photos go to the image server; one that was not kept there is reported, never half-saved. */
class ImagePipelineClientTest {

    private static byte[] image(String format) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 10, BufferedImage.TYPE_INT_RGB), format, out);
        return out.toByteArray();
    }

    @Test
    void jpgAndPngAreSentAsTheyAreAndOtherPicturesBecomeJpg() throws Exception {
        byte[] jpg = image("jpg"), png = image("png");
        assertSame(jpg, ImagePipelineClient.prepare(jpg));
        assertSame(png, ImagePipelineClient.prepare(png));
        byte[] fromGif = ImagePipelineClient.prepare(image("gif"));
        assertEquals(0xff, fromGif[0] & 0xff);
        assertEquals(0xd8, fromGif[1] & 0xff);
    }

    @Test
    void thingsThatAreNotPicturesAreRefused() {
        assertThrows(IllegalArgumentException.class, () -> ImagePipelineClient.prepare("<html>".getBytes()));
        assertThrows(IllegalArgumentException.class, () -> ImagePipelineClient.prepare(new byte[0]));
    }

    @Test
    void returnsTheStoredSizes() throws Exception {
        HttpServer server = server(200, "{\"preview_url\":\"/uploads/p.webp\",\"thumbnail_url\":\"/uploads/t.webp\","
                + "\"zoom_url\":\"/uploads/z.webp\",\"original_url\":\"/uploads/o.webp\"}");
        try {
            var s = new ImagePipelineClient("http://127.0.0.1:" + server.getAddress().getPort()).store(64L, image("jpg"));
            assertEquals(new ImagePipelineClient.Stored("/uploads/p.webp", "/uploads/t.webp", "/uploads/z.webp",
                    "/uploads/o.webp"), s);
        } finally {
            server.stop(0);
        }
    }

    @Test
    void aFailingImageServerIsAnError() throws Exception {
        HttpServer server = server(500, "{}");
        try {
            var client = new ImagePipelineClient("http://127.0.0.1:" + server.getAddress().getPort());
            byte[] jpg = image("jpg");
            assertThrows(IllegalStateException.class, () -> client.store(64L, jpg));
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer server(int status, String json) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/upload-image", ex -> {
            ex.getRequestBody().readAllBytes();
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        server.start();
        return server;
    }
}
