package com.rayler.media;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.util.Iterator;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class MediaStorageService {
    private final Path root;
    private final long maxBytes;
    private final long maxIntelVideoBytes;
    private final long defaultAttachmentBytes;
    private final UserRepository users;
    public MediaStorageService(
            @Value("${rayler.storage.media-dir:./storage/media}") String directory,
            @Value("${rayler.storage.max-image-size-mb:8}") long maxMb,
            @Value("${rayler.storage.max-intel-video-size-mb:512}") long maxIntelVideoMb,
            @Value("${rayler.storage.max-user-upload-size-mb:100}") long maxUserUploadMb,
            UserRepository users) {
        this.root = Path.of(directory).toAbsolutePath().normalize();
        this.maxBytes = Math.max(1, Math.min(maxMb, 100)) * 1024L * 1024L;
        this.maxIntelVideoBytes = Math.max(1, Math.min(maxIntelVideoMb, 1024)) * 1024L * 1024L;
        this.defaultAttachmentBytes = Math.max(1, Math.min(maxUserUploadMb, 1024)) * 1024L * 1024L;
        this.users = users;
        try { Files.createDirectories(root); }
        catch (IOException e) { throw new IllegalStateException("media_storage_unavailable", e); }
    }
    public String storeImage(MultipartFile file, String scope) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("image_required");
        if (file.getSize() > maxBytes) throw new IllegalArgumentException("image_too_large");
        try {
            BufferedImage image;
            try (ImageInputStream input = ImageIO.createImageInputStream(file.getInputStream())) {
                if (input == null) throw new IllegalArgumentException("invalid_image_file");
                Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
                if (!readers.hasNext()) throw new IllegalArgumentException("invalid_image_file");
                ImageReader reader = readers.next();
                try {
                    reader.setInput(input, true, true);
                    String detectedFormat = reader.getFormatName().toLowerCase(Locale.ROOT);
                    if (!detectedFormat.equals("png") && !detectedFormat.equals("jpeg") && !detectedFormat.equals("jpg")) {
                        throw new IllegalArgumentException("image_format_not_supported");
                    }
                    int width = reader.getWidth(0);
                    int height = reader.getHeight(0);
                    long pixels = (long) width * height;
                    if (width < 1 || height < 1 || width > 6000 || height > 6000 || pixels > 20_000_000L)
                        throw new IllegalArgumentException("image_dimensions_invalid");
                    image = reader.read(0);
                } finally {
                    reader.dispose();
                }
            }
            if (image == null) throw new IllegalArgumentException("invalid_image_file");
            String safeScope = scope == null ? "image" : scope.replaceAll("[^a-zA-Z0-9_-]", "");
            String name = safeScope + "-" + UUID.randomUUID().toString().replace("-", "") + ".png";
            Path target = root.resolve(name).normalize();
            if (!target.getParent().equals(root)) throw new IllegalArgumentException("invalid_media_path");
            Path temp = Files.createTempFile(root, ".upload-", ".tmp");
            try {
                if (!ImageIO.write(image, "png", temp.toFile())) throw new IllegalStateException("image_encoder_unavailable");
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temp, target);
                }
            } finally { Files.deleteIfExists(temp); }
            return "/media/" + name;
        } catch (IOException e) { throw new IllegalArgumentException("image_upload_failed", e); }
    }
    public String storeImage(
            MultipartFile file,
            String scope,
            Long uploaderUserId
    ) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("image_required");
        }

        if (uploaderUserId != null) {
            User uploader = users.findById(uploaderUserId)
                    .orElseThrow(() ->
                            new IllegalArgumentException("uploader_not_found")
                    );

            // Owner and superadmin are exempt from personal upload quotas.
            if (!uploader.isOwner() && !uploader.isSuperAdmin()) {
                Integer personalLimit = uploader.getUploadLimitMb();

                long limitMb = personalLimit == null
                        ? defaultAttachmentBytes / (1024L * 1024L)
                        : Math.max(1, personalLimit);

                long allowedBytes = Math.min(1024L, limitMb)
                        * 1024L * 1024L;

                if (file.getSize() > allowedBytes) {
                    throw new IllegalArgumentException("image_too_large");
                }
            }
        }

        // Preserve the existing image validation, decoding and PNG normalization.
        return storeImage(file, scope);
    }
    /**
     * Store editor media for the Intel editorial feed. Images are decoded and
     * normalized through storeImage; video is accepted only for MP4/WebM and
     * checked using both the extension and container signature.
     */
    public String storeIntelMedia(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("media_required");
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = original.lastIndexOf('.');
        String extension = dot >= 0 ? original.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (Set.of("png", "jpg", "jpeg").contains(extension)) return storeImage(file, "intel");
        if (!Set.of("mp4", "webm").contains(extension)) throw new IllegalArgumentException("intel_media_type_not_supported");
        if (file.getSize() > maxIntelVideoBytes) throw new IllegalArgumentException("intel_video_too_large");

        try {
            byte[] header = new byte[12];
            try (var input = file.getInputStream()) {
                int read = input.read(header);
                if (read < 8) throw new IllegalArgumentException("intel_video_invalid");
            }
            boolean validMp4 = extension.equals("mp4") && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p';
            boolean validWebm = extension.equals("webm") && (header[0] & 0xff) == 0x1a && (header[1] & 0xff) == 0x45
                    && (header[2] & 0xff) == 0xdf && (header[3] & 0xff) == 0xa3;
            if (!validMp4 && !validWebm) throw new IllegalArgumentException("intel_video_invalid");

            String name = "intel-" + UUID.randomUUID().toString().replace("-", "") + "." + extension;
            Path target = root.resolve(name).normalize();
            if (!target.getParent().equals(root)) throw new IllegalArgumentException("invalid_media_path");
            try (var input = file.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return "/media/" + name;
        } catch (IOException e) {
            throw new IllegalArgumentException("intel_media_upload_failed", e);
        }
    }

    /** Store a product tutorial video; regular admins follow their personal upload quota. */
    public String storeTutorialVideo(MultipartFile file, Long uploaderUserId) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("tutorial_video_required");
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = original.lastIndexOf('.');
        String extension = dot >= 0 ? original.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (!Set.of("mp4", "webm").contains(extension)) throw new IllegalArgumentException("tutorial_video_format_not_supported");
        try (var input = file.getInputStream()) {
            byte[] header = new byte[12];
            int read = input.read(header);
            boolean validMp4 = extension.equals("mp4") && read >= 8 && header[4] == 'f' && header[5] == 't' && header[6] == 'y' && header[7] == 'p';
            boolean validWebm = extension.equals("webm") && read >= 4 && (header[0] & 0xff) == 0x1a
                    && (header[1] & 0xff) == 0x45 && (header[2] & 0xff) == 0xdf && (header[3] & 0xff) == 0xa3;
            if (!validMp4 && !validWebm) throw new IllegalArgumentException("tutorial_video_invalid");
        } catch (IOException e) {
            throw new IllegalArgumentException("tutorial_video_read_failed", e);
        }
        // storeAttachment enforces 100 MB by default, per-account overrides,
        // and owner/superuser application-level exemption.
        return storeAttachment(file, "tutorial", uploaderUserId);
    }

    /** Generic attachment storage for support tickets and live chat. */
    private static final Set<String> ALLOWED_ATTACHMENTS = Set.of(
            "png", "jpg", "jpeg", "gif", "webp", "pdf", "txt", "log", "zip", "json", "csv", "mp4", "webm");

    public String storeAttachment(MultipartFile file, String scope, Long uploaderUserId) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("attachment_required");
        long allowedBytes = defaultAttachmentBytes;
        if (uploaderUserId != null) {
            User uploader = users.findById(uploaderUserId).orElseThrow(() -> new IllegalArgumentException("uploader_not_found"));
            // Owner and superuser are exempt from the application-level quota. A regular admin
            // intentionally receives the same quota as a regular account.
            if (!uploader.isOwner() && !uploader.isSuperAdmin()) {
                Integer personalLimit = uploader.getUploadLimitMb();
                long limitMb = personalLimit == null ? defaultAttachmentBytes / (1024L * 1024L) : Math.max(1, personalLimit);
                allowedBytes = Math.min(1024L, limitMb) * 1024L * 1024L;
            } else {
                allowedBytes = 1024L * 1024L * 1024L; // transport/container limit still applies
            }
        }
        if (file.getSize() > allowedBytes) throw new IllegalArgumentException("attachment_too_large");
        String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = original.lastIndexOf('.');
        String extension = dot >= 0 ? original.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        if (!ALLOWED_ATTACHMENTS.contains(extension)) throw new IllegalArgumentException("attachment_type_not_supported");
        String safeScope = scope == null ? "file" : scope.replaceAll("[^a-zA-Z0-9_-]", "");
        String name = safeScope + "-" + UUID.randomUUID().toString().replace("-", "") + "." + extension;
        Path target;
        try {
            target = root.resolve(name).normalize();
            if (!target.getParent().equals(root)) throw new IllegalArgumentException("invalid_media_path");
            try (var input = file.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("attachment_upload_failed", e);
        }
        return "/media/" + name;
    }

    public void deleteManaged(String publicPath) {
        if (publicPath == null || !publicPath.startsWith("/media/")) return;
        String name = publicPath.substring("/media/".length());
        if (!name.matches("[a-zA-Z0-9_-]{1,100}\\.(png|jpg|jpeg|gif|webp|pdf|txt|log|zip|json|csv|mp4|webm)")) return;
        try { Files.deleteIfExists(root.resolve(name).normalize()); } catch (IOException ignored) { }
    }
    public Path root() { return root; }
}
