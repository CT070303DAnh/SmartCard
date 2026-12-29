package com.footballcard.card;

import com.footballcard.applet.CardConstants;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.smartcardio.ResponseAPDU;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLConnection;
import java.util.Arrays;
import java.util.Iterator;

/**
 * Cum 6 (POS Card): Pipeline xu ly anh dai dien (crop vuong 100x100, nen JPEG <= 6.128B,
 * fallback 72x72) va doc/ghi anh len EEPROM the bang APDU Chunking 200B/goi.
 */
public class CardAvatarService {

    private final CardTransportSession transport;
    private final CardRsaSecurityService rsa;

    public CardAvatarService(CardTransportSession transport, CardRsaSecurityService rsa) {
        this.transport = transport;
        this.rsa = rsa;
    }

    /**
     * Luu anh dai dien chu the (JPEG <= 6128 bytes) xuong chip theo tung goi 200B va ma hoa AES.
     */
    public void saveAvatar(byte[] jpegBytes) throws SmartCardService.CardException {
        transport.requireCard();
        int avatarLen = (jpegBytes == null) ? 0 : jpegBytes.length;
        if (avatarLen > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            throw new SmartCardService.CardException(
                    "Dung lượng ảnh sau nén (" + avatarLen + " bytes) vượt quá giới hạn EEPROM thẻ ("
                            + CardConstants.MAX_AVATAR_PLAIN_LEN + " bytes)!",
                    CardConstants.SW_DATA_TOO_LARGE & 0xFFFF);
        }
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("SAVE_AVATAR", avatarLen == 0 ? "Xóa ảnh chủ thẻ" : "Lưu ảnh chủ thẻ", "len=" + avatarLen);
        }
        if (avatarLen == 0) {
            ResponseAPDU resp = transport.send(CardConstants.INS_SET_AVATAR_CHUNK, 0x00, 0x01, null);
            transport.checkSW(resp, "Xoa anh dai dien that bai");
            return;
        }
        int chunkSize = CardConstants.AVATAR_CHUNK_SIZE;
        int totalChunks = (avatarLen + chunkSize - 1) / chunkSize;
        for (int i = 0; i < totalChunks; i++) {
            int start = i * chunkSize;
            int end = Math.min(start + chunkSize, avatarLen);
            byte[] slice = Arrays.copyOfRange(jpegBytes, start, end);
            int flags = (i == totalChunks - 1) ? 0x01 : 0x00;
            ResponseAPDU resp = transport.send(CardConstants.INS_SET_AVATAR_CHUNK, i, flags, slice);
            transport.checkSW(resp, "Luu anh dai dien that bai (goi " + i + ")");
        }
    }

    /**
     * Doc va giai ma anh dai dien chu the tu EEPROM theo tung goi 200B.
     */
    public byte[] readAvatar() throws SmartCardService.CardException {
        transport.requireCard();
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("READ_AVATAR", "Đọc ảnh chủ thẻ", "");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int maxChunks = (CardConstants.MAX_AVATAR_PLAIN_LEN / CardConstants.AVATAR_CHUNK_SIZE) + 2;
        for (int i = 0; i < maxChunks; i++) {
            ResponseAPDU resp = transport.send(CardConstants.INS_GET_AVATAR_CHUNK, i, 0x00, null);
            transport.checkSW(resp, "Doc anh dai dien that bai");
            byte[] part = resp.getData();
            if (part == null || part.length == 0) {
                break;
            }
            out.write(part, 0, part.length);
            if (part.length < CardConstants.AVATAR_CHUNK_SIZE) {
                break;
            }
        }
        return out.toByteArray();
    }

    // ===== PIPELINE NEN ANH (PURE JDK) =====

    public static byte[] compressAvatarFromFile(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Không tìm thấy file ảnh đã chọn!");
        }
        BufferedImage img = ImageIO.read(file);
        if (img == null) {
            throw new IOException("Định dạng file ảnh không hợp lệ! Hãy chọn ảnh JPG hoặc PNG.");
        }
        return compressAvatar(img);
    }

    public static byte[] compressAvatarFromUrl(String urlStr) throws IOException {
        if (urlStr == null || urlStr.trim().isEmpty()) {
            return new byte[0];
        }
        URLConnection conn = URI.create(urlStr.trim()).toURL().openConnection();
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(4000);
        try (InputStream in = conn.getInputStream()) {
            BufferedImage img = ImageIO.read(in);
            if (img == null) {
                return new byte[0];
            }
            return compressAvatar(img);
        }
    }

    public static byte[] compressAvatar(BufferedImage src) throws IOException {
        if (src == null) {
            throw new IOException("Ảnh đầu vào rỗng!");
        }
        int size = Math.min(src.getWidth(), src.getHeight());
        int x = (src.getWidth() - size) / 2;
        int y = (src.getHeight() - size) / 2;
        BufferedImage cropped = src.getSubimage(x, y, size, size);

        int targetDim = 100;
        BufferedImage resized = new BufferedImage(targetDim, targetDim, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = resized.createGraphics();
        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, targetDim, targetDim);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.drawImage(cropped, 0, 0, targetDim, targetDim, null);
        g2.dispose();

        float[] qualities = { 0.80f, 0.65f, 0.50f, 0.35f, 0.22f };
        for (float q : qualities) {
            byte[] encoded = encodeJpeg(resized, q);
            if (encoded.length <= CardConstants.MAX_AVATAR_PLAIN_LEN) {
                return encoded;
            }
        }
        // Fallback: giam kich thuoc xuong 72x72 neu anh qua nhieu chi tiet
        BufferedImage smaller = new BufferedImage(72, 72, BufferedImage.TYPE_INT_RGB);
        Graphics2D g3 = smaller.createGraphics();
        g3.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g3.drawImage(resized, 0, 0, 72, 72, null);
        g3.dispose();
        byte[] compact = encodeJpeg(smaller, 0.50f);
        if (compact.length > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            throw new IOException("Ảnh quá lớn không thể nén dưới 6KB!");
        }
        return compact;
    }

    private static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }
}
