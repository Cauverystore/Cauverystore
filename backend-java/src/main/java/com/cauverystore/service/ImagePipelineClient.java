package com.cauverystore.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

/**
 * Hands a product photo to the image server, which keeps it on storage that survives updates.
 *
 * Photos must never be written to this server's own disk: it is wiped every time the store is
 * updated, which is how twenty products lost all of their photos.
 */
@Component
public class ImagePipelineClient {

    /** The image server's own limit (image-service MAX_FILE_SIZE_MB). */
    static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_SIDE = 2000;

    /** Server-relative links to the stored sizes. */
    public record Stored(String preview, String thumbnail, String zoom, String original) {}

    private final String imageServiceUrl;
    private final RestTemplate imageService;

    public ImagePipelineClient(@Value("${app.image-service.url:http://localhost:9092}") String imageServiceUrl) {
        this.imageServiceUrl = imageServiceUrl;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(5000);
        f.setReadTimeout(30000);
        this.imageService = new RestTemplate(f);
    }

    /** Stores one photo. Throws, with a reason a person can read, if it was not kept. */
    public Stored store(Long productId, byte[] bytes) {
        byte[] ready = prepare(bytes);
        boolean png = isPng(ready);
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        HttpHeaders part = new HttpHeaders();
        part.setContentType(png ? MediaType.IMAGE_PNG : MediaType.IMAGE_JPEG);
        body.add("image", new HttpEntity<>(new ByteArrayResource(ready) {
            @Override
            public String getFilename() {
                return png ? "photo.png" : "photo.jpg";
            }
        }, part));
        body.add("product_id", String.valueOf(productId));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<Map> resp;
        try {
            resp = imageService.postForEntity(imageServiceUrl + "/upload-image",
                    new HttpEntity<>(body, headers), Map.class);
        } catch (Exception e) {
            throw new IllegalStateException("the image server could not store it, please try again", e);
        }
        Map<?, ?> sizes = resp.getBody();
        if (sizes == null || sizes.get("preview_url") == null) {
            throw new IllegalStateException("the image server did not accept it");
        }
        return new Stored(str(sizes.get("preview_url")), str(sizes.get("thumbnail_url")),
                str(sizes.get("zoom_url")), str(sizes.get("original_url")));
    }

    /** The image server takes JPG and PNG up to 5 MB; anything else readable becomes a JPG. */
    static byte[] prepare(byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new IllegalArgumentException("the file is empty");
        if (bytes.length <= MAX_BYTES && (isPng(bytes) || isJpeg(bytes))) return bytes;
        BufferedImage img;
        try {
            img = ImageIO.read(new ByteArrayInputStream(bytes));
        } catch (Exception e) {
            img = null;
        }
        if (img == null) throw new IllegalArgumentException("only JPG and PNG photos can be used");
        byte[] jpg = toJpeg(img);
        if (jpg.length > MAX_BYTES) throw new IllegalArgumentException("the photo is larger than 5 MB");
        return jpg;
    }

    private static byte[] toJpeg(BufferedImage img) {
        double scale = Math.min(1.0, (double) MAX_SIDE / Math.max(img.getWidth(), img.getHeight()));
        int w = Math.max(1, (int) (img.getWidth() * scale)), h = Math.max(1, (int) (img.getHeight() * scale));
        BufferedImage rgb = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(img, 0, 0, w, h, Color.WHITE, null); // see-through areas become white, not black
        g.dispose();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.9f);
            writer.setOutput(ios);
            writer.write(null, new IIOImage(rgb, null, null), param);
        } catch (java.io.IOException e) {
            throw new IllegalStateException("the photo could not be read", e);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    private static boolean isPng(byte[] b) {
        return b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }

    private static boolean isJpeg(byte[] b) {
        return b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff;
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }
}
