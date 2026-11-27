package com.rayler.community;

import com.rayler.media.MediaStorageService;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.Locale;
import java.util.Set;

/** Validated media uploads shared by community threads and replies. */
@Service
public class CommunityMediaService {
    private static final long MAX_IMAGE_BYTES = 5L * 1024L * 1024L;
    private static final Set<String> VIDEO_EXTENSIONS = Set.of("mp4", "webm");

    private final MediaStorageService storage;

    public CommunityMediaService(MediaStorageService storage) {
        this.storage = storage;
    }

    public String store(MultipartFile file, Long uploaderUserId) {
        if (file == null || file.isEmpty()) throw new IllegalArgumentException("media_required");
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
        int dot = name.lastIndexOf('.');
        String extension = dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";

        if (contentType.startsWith("image/")) {
            if (file.getSize() > MAX_IMAGE_BYTES) throw new IllegalArgumentException("image_too_large");
            if (!Set.of("png", "jpg", "jpeg").contains(extension)) {
                throw new IllegalArgumentException("image_format_not_supported");
            }
            return storage.storeImage(file, "community", uploaderUserId);
        }
        if (VIDEO_EXTENSIONS.contains(extension) &&
                (contentType.equals("video/mp4") || contentType.equals("video/webm") || contentType.equals("application/octet-stream"))) {
            return storage.storeTutorialVideo(file, uploaderUserId);
        }
        throw new IllegalArgumentException("community_media_type_not_supported");
    }
}
