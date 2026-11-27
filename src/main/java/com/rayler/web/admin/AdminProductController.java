package com.rayler.web.admin;

import com.rayler.download.DownloadService;
import ir.mira.authorization.MiraAuthorize;
import com.rayler.product.ProductService;
import com.rayler.security.CurrentUser;
import com.rayler.admin.AdminAuditService;
import com.rayler.media.MediaStorageService;
import com.rayler.util.BaseResponse;
import com.rayler.util.MessageUtil;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.beans.factory.annotation.Value;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipEntry;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.List;

@RestController
@RequestMapping("/v1/admin/products")
@MiraAuthorize(roles = {"admin", "superuser"})
public class AdminProductController {

    private final ProductService products;
    private final DownloadService downloads;
    private final CurrentUser currentUser;
    private final AdminAuditService audit;
    private final MediaStorageService media;
    private final MessageUtil messages;
    @Value("${rayler.storage.packages-dir:./storage/packages}") private String packagesDirectory;
    @Value("${rayler.download.max-package-size-mb:1024}") private long maxPackageSizeMb;

    public AdminProductController(
            ProductService products,
            DownloadService downloads,
            CurrentUser currentUser,
            AdminAuditService audit,
            MediaStorageService media,
            MessageUtil messages
    ) {
        this.products = products;
        this.downloads = downloads;
        this.currentUser = currentUser;
        this.audit = audit;
        this.media = media;
        this.messages = messages;
    }

    @GetMapping
    public Object list(@RequestParam(defaultValue = "false") boolean includeArchived,
                       @RequestParam(required = false) String q,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false, name = "categoryId") Long categoryId,
                       @RequestParam(required = false, name = "category_id") Long categoryIdSnake,
                       @RequestParam(defaultValue = "0") int page,
                       @RequestParam(defaultValue = "24") int size) {
        currentUser.requireAdmin();
        Long category = categoryId != null ? categoryId : categoryIdSnake;
        return products.adminList(includeArchived, q, status, category, page, size);
    }

    @PostMapping
    public Object create(@RequestBody Map<String, Object> body) {
        var admin = currentUser.requireAdmin(); // regular admins cannot create products
        String code = str(body.getOrDefault("code", body.getOrDefault("product_id", body.get("id"))));
        String name = str(body.getOrDefault("displayName", body.get("display_name")));
        String description = str(body.get("description"));
        // Product icons are uploaded through the dedicated multipart endpoint.
        if (body.containsKey("icon_url") || body.containsKey("iconUrl")) {
            throw new IllegalArgumentException("product_icon_must_be_uploaded");
        }
        Long categoryId = body.get("categoryId") == null ? null : Long.valueOf(String.valueOf(body.get("categoryId")));
        Object created = products.adminCreate(code, name, description, null, categoryId);
        if (body.containsKey("trial_features") || body.containsKey("trialFeatures")) {
            created = products.adminSetTrialFeatures(code,
                    body.getOrDefault("trial_features", body.get("trialFeatures")));
        }
        if (body.containsKey("developers")) {
            created = products.adminSetDevelopers(code, body.get("developers"));
        }
        audit.record(admin.getExternalId(), "product_created", "product", code,
                Map.of("display_name", name == null ? "" : name));
        return created;
    }

    @PatchMapping("/{id}")
    public Object update(
            @PathVariable("id") Long id,
            @RequestBody Map<String, Object> body
    ) {
        var admin = currentUser.requireAdmin(); // the per-section permission map decides the level
        if (body.containsKey("icon_url") || body.containsKey("iconUrl")) {
            throw new IllegalArgumentException("product_icon_must_be_uploaded");
        }
        Object updated = products.adminUpdate(
                id, str(body.get("displayName")), str(body.get("description")), str(body.get("status")));
        if (body.containsKey("categoryId")) updated = products.adminSetCategory(String.valueOf(id), body.get("categoryId") == null ? null : Long.valueOf(String.valueOf(body.get("categoryId"))));
        if (body.containsKey("trial_features") || body.containsKey("trialFeatures")) {
            updated = products.adminSetTrialFeatures(String.valueOf(id),
                    body.getOrDefault("trial_features", body.get("trialFeatures")));
        }
        if (body.containsKey("banner_url") || body.containsKey("bannerUrl")) {
            // Catalog presets ("catalog:aurora") are set inline; real images go through the upload endpoint.
            updated = products.adminUpdateBanner(String.valueOf(id),
                    str(body.getOrDefault("banner_url", body.get("bannerUrl"))));
        }
        if (body.containsKey("developers")) {
            updated = products.adminSetDevelopers(String.valueOf(id), body.get("developers"));
        }
        audit.record(admin.getExternalId(), "product_updated", "product", String.valueOf(id),
                Map.of("fields", String.join(",", body.keySet())));
        return updated;
    }

    @GetMapping("/{productId}/plans")
    public ResponseEntity<?> plans(@PathVariable("productId") String productIdentifier) {
        currentUser.requireAdmin();
        return BaseResponse.ok(products.adminPlans(products.resolveProduct(productIdentifier).getId()), "ok");
    }

    @PostMapping("/{productId}/plans")
    public ResponseEntity<?> createPlan(
            @PathVariable("productId") String productIdentifier,
            @RequestBody Map<String, Object> body
    ) {
        currentUser.requireAdmin();
        return BaseResponse.created(products.adminCreatePlan(products.resolveProduct(productIdentifier).getId(), body), "created");
    }

    @PostMapping(value = "/{productId}/releases", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> publishRelease(
            @PathVariable("productId") String productIdentifier,
            @RequestBody Map<String, Object> body
    ) {
        var admin = currentUser.requireAdmin();

        String version = str(body.get("version"));
        String packagePath = str(body.get("packagePath"));
        String manifestJson = str(body.get("manifestJson"));
        String channel = str(body.get("channel"));

        if (version == null || packagePath == null) {
            return BaseResponse.response(
                    null,
                    "version_and_packagePath_required",
                    HttpStatus.BAD_REQUEST,
                    null
            );
        }

        Object published = downloads.adminPublishRelease(
                products.resolveProduct(productIdentifier).getId(), version, packagePath, manifestJson, channel);
        audit.record(admin.getExternalId(), "release_published", "release", productIdentifier + ":" + version, Map.of("channel", channel == null ? "stable" : channel));
        return BaseResponse.created(published, "published");
    }


    /** Multipart release upload matching Python admin_products.upload_release. */
    @PostMapping(value = "/{productId}/releases", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object uploadRelease(
            @PathVariable("productId") String productId,
            @RequestParam("version") String version,
            @RequestParam(defaultValue = "stable", name = "channel") String channel,
            @RequestParam(name = "min_launcher_version", defaultValue = "1.0.0") String minLauncherVersion,
            @RequestParam(name = "driver_required", defaultValue = "false") boolean driverRequired,
            @RequestPart(value = "setup", required = false) MultipartFile setupFile,
            @RequestPart(value = "setup_msi", required = false) MultipartFile setupMsiFile,
            @RequestPart("package") MultipartFile uploaded
    ) {
        var admin = currentUser.requireAdmin();

        Path uploadedTarget = null;
        Path setupTarget = null;
        Path msiTarget = null;
        boolean releasePublished = false;

        try {
            if (uploaded.isEmpty()) {
                throw new IllegalArgumentException("package_required");
            }

            long packageLimitBytes = Math.multiplyExact(
                    Math.max(1L, Math.min(maxPackageSizeMb, 1024L)),
                    1024L * 1024L
            );

            if (uploaded.getSize() > packageLimitBytes) {
                throw new IllegalArgumentException("package_too_large");
            }

            if (!productId.matches("[A-Za-z0-9_-]{1,64}")
                    || !version.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,31}")) {
                throw new IllegalArgumentException("invalid_release_identifier");
            }

            Path root = Path.of(packagesDirectory)
                    .toAbsolutePath()
                    .normalize();

            // Every uploaded package gets an immutable unique path.
            // Existing published releases must never be overwritten.
            Path target = root.resolve(productId)
                    .resolve(version + "-" + java.util.UUID.randomUUID() + ".zip")
                    .normalize();

            if (!target.startsWith(root)) {
                throw new IllegalArgumentException("invalid_package_path");
            }

            uploadedTarget = target;

            Files.createDirectories(target.getParent());

            try (var input = uploaded.getInputStream()) {
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }

            List<Map<String, Object>> fileList = new ArrayList<>();
            Set<String> seenEntries = new HashSet<>();

            long maxExpandedBytes = packageLimitBytes;
            long totalExpandedBytes = 0L;

            int entryCount = 0;

            Set<String> reservedNames = Set.of(
                    "CON", "PRN", "AUX", "NUL",
                    "COM1", "COM2", "COM3", "COM4", "COM5",
                    "COM6", "COM7", "COM8", "COM9",
                    "LPT1", "LPT2", "LPT3", "LPT4", "LPT5",
                    "LPT6", "LPT7", "LPT8", "LPT9"
            );

            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(target))) {

                ZipEntry entry;

                while ((entry = zip.getNextEntry()) != null) {

                    if (++entryCount > 100_000) {
                        throw new IllegalArgumentException("too_many_zip_entries");
                    }

                    String rawName = entry.getName();

                    if (rawName == null || rawName.isBlank()) {
                        throw new IllegalArgumentException("invalid_path_in_zip");
                    }

                    // Normalize Windows and Unix separators BEFORE directory detection.
                    String name = rawName.replace('\\', '/');

                    // A directory can end with either separator in the original ZIP.
                    boolean directory = entry.isDirectory() || name.endsWith("/");

                    // Remove the final slash from directory paths.
                    if (directory && name.endsWith("/")) {
                        name = name.substring(0, name.length() - 1);
                    }

                    // Reject empty, absolute and Windows drive paths.
                    if (name.isBlank()
                            || name.startsWith("/")
                            || name.matches("^[A-Za-z]:.*")
                            || name.chars().anyMatch(c -> c < 32)) {
                        throw new IllegalArgumentException("invalid_path_in_zip");
                    }

                    // Validate every path segment.
                    String[] segments = name.split("/", -1);

                    for (String segment : segments) {

                        if (segment.isBlank()
                                || segment.equals(".")
                                || segment.equals("..")
                                || segment.endsWith(".")
                                || segment.endsWith(" ")
                                || segment.chars().anyMatch(
                                c -> "<>:\"|?*".indexOf(c) >= 0
                        )) {
                            throw new IllegalArgumentException("invalid_path_in_zip");
                        }

                        String stem = segment.split("\\.", 2)[0]
                                .toUpperCase(java.util.Locale.ROOT);

                        if (reservedNames.contains(stem)) {
                            throw new IllegalArgumentException("reserved_path_in_zip");
                        }
                    }

                    // IMPORTANT:
                    // Directory entries are validated but NEVER added to manifest.files.
                    if (!directory) {

                        String normalizedKey = name.toLowerCase(
                                java.util.Locale.ROOT
                        );

                        if (!seenEntries.add(normalizedKey)) {
                            throw new IllegalArgumentException("duplicate_path_in_zip");
                        }

                        MessageDigest digest = MessageDigest.getInstance("SHA-256");

                        long size = 0L;

                        byte[] buffer = new byte[64 * 1024];
                        int n;

                        while ((n = zip.read(buffer)) > 0) {

                            size += n;
                            totalExpandedBytes += n;

                            if (totalExpandedBytes > maxExpandedBytes) {
                                throw new IllegalArgumentException(
                                        "expanded_package_too_large"
                                );
                            }

                            digest.update(buffer, 0, n);
                        }

                        Map<String, Object> file = new java.util.LinkedHashMap<>();

                        file.put("path", name);
                        file.put("size", size);
                        file.put(
                                "sha256",
                                HexFormat.of().formatHex(digest.digest())
                        );

                        fileList.add(file);
                    }

                    zip.closeEntry();
                }

                if (fileList.isEmpty()) {
                    throw new IllegalArgumentException("empty_zip");
                }

            } catch (java.util.zip.ZipException badZip) {

                Files.deleteIfExists(target);

                throw new IllegalArgumentException("invalid_zip");

            } catch (Exception invalidArchive) {

                Files.deleteIfExists(target);

                throw invalidArchive;
            }

            // Build release manifest.
            Map<String, Object> manifest = new java.util.LinkedHashMap<>();

            manifest.put("files", fileList);
            manifest.put("driver_required", driverRequired);
            manifest.put("min_launcher_version", minLauncherVersion);

            // Optional Setup(.exe)/Setup(.msi) side artifacts: the website
            // upload form already sends them; persist next to the package and
            // stamp setup_path / setup_msi_path (+ size and checksum) into the
            // manifest — the same keys DownloadService's ticket builder reads.
            try {
                if (setupFile != null && !setupFile.isEmpty()) {
                    if (setupFile.getSize() > packageLimitBytes) {
                        throw new IllegalArgumentException("setup_too_large");
                    }
                    setupTarget = target.resolveSibling(target.getFileName() + ".setup.exe");
                    try (var input = setupFile.getInputStream()) {
                        Files.copy(input, setupTarget, StandardCopyOption.REPLACE_EXISTING);
                    }
                    manifest.put("setup_path", setupTarget.toString());
                    manifest.put("setup_size", setupFile.getSize());
                    manifest.put("setup_sha256", sha256Of(setupTarget));
                }
                if (setupMsiFile != null && !setupMsiFile.isEmpty()) {
                    if (setupMsiFile.getSize() > packageLimitBytes) {
                        throw new IllegalArgumentException("setup_too_large");
                    }
                    msiTarget = target.resolveSibling(target.getFileName() + ".setup.msi");
                    try (var input = setupMsiFile.getInputStream()) {
                        Files.copy(input, msiTarget, StandardCopyOption.REPLACE_EXISTING);
                    }
                    manifest.put("setup_msi_path", msiTarget.toString());
                    manifest.put("setup_msi_size", setupMsiFile.getSize());
                    manifest.put("setup_msi_sha256", sha256Of(msiTarget));
                }
            } catch (IllegalArgumentException setupReject) {
                cleanupSideArtifacts(setupTarget, msiTarget);
                throw setupReject;
            } catch (Exception setupFailure) {
                cleanupSideArtifacts(setupTarget, msiTarget);
                throw new IllegalArgumentException("setup_upload_failed");
            }

            String manifestJson =
                    new tools.jackson.databind.json.JsonMapper()
                            .writeValueAsString(manifest);

            Map<String, Object> result;

            try {

                result = downloads.adminPublishRelease(
                        products.resolveProduct(productId).getId(),
                        version,
                        target.toString(),
                        manifestJson,
                        channel,
                        minLauncherVersion
                );

                releasePublished = true;

            } catch (RuntimeException publishFailure) {

                Files.deleteIfExists(target);

                throw publishFailure;
            }

            result.put("size_bytes", uploaded.getSize());
            result.put("files_count", fileList.size());

            audit.record(
                    admin.getExternalId(),
                    "release_published",
                    "release",
                    productId + ":" + version,
                    Map.of(
                            "channel", channel,
                            "size_bytes", uploaded.getSize(),
                            "files_count", fileList.size()
                    )
            );

            return result;

        } catch (IllegalArgumentException e) {

            if (!releasePublished && uploadedTarget != null) {
                try {
                    Files.deleteIfExists(uploadedTarget);
                } catch (Exception ignored) {
                }
            }

            if (!releasePublished) {
                cleanupSideArtifacts(setupTarget, msiTarget);
            }

            throw e;

        } catch (Exception e) {

            if (!releasePublished && uploadedTarget != null) {
                try {
                    Files.deleteIfExists(uploadedTarget);
                } catch (Exception ignored) {
                }
            }

            if (!releasePublished) {
                cleanupSideArtifacts(setupTarget, msiTarget);
            }

            throw new IllegalStateException("release_upload_failed", e);
        }
    }

    /** Deletes optional setup artifacts left behind by a failed upload. */
    private static void cleanupSideArtifacts(Path setupTarget, Path msiTarget) {
        try {
            if (setupTarget != null) Files.deleteIfExists(setupTarget);
        } catch (Exception ignored) {
        }
        try {
            if (msiTarget != null) Files.deleteIfExists(msiTarget);
        } catch (Exception ignored) {
        }
    }


    /**
     * Files the launcher self-update contract requires inside the zip. Must
     * stay in sync with build.py verify_zip_layout and the launcher's
     * validateStaging: RaylerLauncher.exe / app/... / runtime/ at the archive
     * root (flat layout, no wrapper folder). Vite asset filenames inside
     * app/ui/assets are content-hashed, so that directory is checked
     * separately in validateLauncherPackage instead of by exact name.
     */
    private static final Set<String> LAUNCHER_PACKAGE_REQUIRED = Set.of(
            "raylerlauncher.exe",
            "app/raylerlauncher.cfg",
            "app/raylerlauncher.jar",
            "app/config.json",
            "app/public_key.pem",
            "app/ui/index.html",
            "runtime/lib/modules",
            "app/assets/rayler.png"
    );

    /**
     * Rejects launcher zips that can never pass the client self-update checks,
     * so the admin sees the real cause here instead of every user failing with
     * a cryptic launcher_release_config_mismatch after publishing.
     */
    private void validateLauncherPackage(Set<String> entries, String configJson, String version, String channel) {
        List<String> missing = LAUNCHER_PACKAGE_REQUIRED.stream()
                .filter(required -> !entries.contains(required))
                .toList();
        boolean uiAssetsPresent = entries.stream().anyMatch(entry -> entry.startsWith("app/ui/assets/"));
        if (!missing.isEmpty() || !uiAssetsPresent) {
            List<String> problems = new ArrayList<>(missing);
            if (!uiAssetsPresent) problems.add("app/ui/assets/*");
            throw new IllegalArgumentException(messages.format(
                    "launcher_package_layout_invalid", String.join(", ", problems)));
        }
        if (configJson == null || configJson.isBlank()) {
            throw new IllegalArgumentException("launcher_package_missing_config");
        }
        tools.jackson.databind.JsonNode config;
        try {
            config = new JsonMapper().readTree(configJson);
        } catch (Exception badConfig) {
            throw new IllegalArgumentException("launcher_package_config_invalid");
        }
        String packagedVersion = config.path("client_version").asText("");
        String packagedChannel = config.path("channel").asText("stable");
        if (!version.equals(packagedVersion)) {
            throw new IllegalArgumentException(messages.format(
                    "launcher_release_config_mismatch", packagedVersion.isBlank() ? "-" : packagedVersion, version));
        }
        if (channel != null && !channel.isBlank() && !channel.equalsIgnoreCase(packagedChannel)) {
            throw new IllegalArgumentException(messages.format(
                    "launcher_release_channel_mismatch", packagedChannel, channel));
        }
    }

    @GetMapping("/{productId}")
    public Object get(@PathVariable("productId") String productId) {
        currentUser.requireAdmin();
        return products.adminGet(productId);
    }

    @PatchMapping("/{productId}/status")
    public Object setStatus(@PathVariable("productId") String productId,
                            @RequestBody Map<String, String> body) {
        var admin = currentUser.requireAdmin();
        Object updated = products.adminSetStatus(productId, body.get("status"));
        audit.record(admin.getExternalId(), "product_status_changed", "product", productId, Map.of("status", body.getOrDefault("status", "")));
        return updated;
    }

    @DeleteMapping("/{productId}")
    public Object delete(@PathVariable("productId") String productId) {
        var admin = currentUser.requireAdmin();
        Map<String,Object> before = products.adminGet(productId);
        Object deleted = products.adminDelete(productId);
        String action = deleted instanceof Map<?,?> m ? String.valueOf(m.get("action")) : "unknown";
        if ("deleted".equals(action) || "purged".equals(action)) {
            media.deleteManaged(before.get("icon_url") == null ? null : String.valueOf(before.get("icon_url")));
            media.deleteManaged(before.get("banner_url") == null ? null : String.valueOf(before.get("banner_url")));
        }
        audit.record(admin.getExternalId(), "product_deleted", "product", productId, Map.of("action", action));
        return deleted;
    }

    @PostMapping("/{productId}/releases/{version}/status")
    public Object releaseStatus(@PathVariable("productId") String productId,
                                @PathVariable("version") String version,
                                @RequestBody Map<String, String> body) {
        var admin = currentUser.requireAdmin();
        Object updated = products.adminUpdateReleaseStatus(productId, version, body.get("status"));
        audit.record(admin.getExternalId(), "release_status_changed", "release", productId + ":" + version, Map.of("status", body.getOrDefault("status", "")));
        return updated;
    }

    @GetMapping("/{productId}/releases/all")
    public Object allReleases(@PathVariable("productId") String productId) {
        currentUser.requireAdmin();
        return products.adminListReleases(productId);
    }

    /** Current live process count, broken down by product release version. */
    @GetMapping("/{productId}/live")
    public Object liveUsage(@PathVariable("productId") String productId) {
        currentUser.requireAdmin();
        return products.adminLiveUsage(productId);
    }


    /** Identity list backing the admin "who is online" action. */
    @GetMapping("/{productId}/live/users")
    public Object liveUsers(@PathVariable("productId") String productId,
                            @RequestParam(required = false) String version) {
        currentUser.requireAdmin();
        return Map.of("items", products.adminLiveUsers(productId, version), "window_seconds", 45);
    }

    @PostMapping(value = "/{productId}/icon", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object uploadIcon(@PathVariable String productId, @RequestPart("file") MultipartFile file) {
        var admin = currentUser.requireAdmin();
        Map<String,Object> before = products.adminGet(productId);
        String previousIcon = before.get("icon_url") == null ? null : String.valueOf(before.get("icon_url"));
        String iconPath = media.storeImage(file, "product");
        Object updated;
        try {
            updated = products.adminUpdateIcon(productId, iconPath);
        } catch (RuntimeException failure) {
            media.deleteManaged(iconPath);
            throw failure;
        }
        if (previousIcon != null && !previousIcon.equals(iconPath)) media.deleteManaged(previousIcon);
        audit.record(admin.getExternalId(), "product_icon_uploaded", "product", productId, Map.of());
        return updated;
    }

    /** Wide banner image for the product (shown on cards + detail hero). */
    @PostMapping(value = "/{productId}/banner", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Object uploadBanner(@PathVariable String productId, @RequestPart("file") MultipartFile file) {
        var admin = currentUser.requireAdmin();
        Map<String,Object> before = products.adminGet(productId);
        String previous = before.get("banner_url") == null ? null : String.valueOf(before.get("banner_url"));
        String bannerPath = media.storeImage(file, "product-banner");
        Object updated;
        try {
            updated = products.adminUpdateBanner(productId, bannerPath);
        } catch (RuntimeException failure) {
            media.deleteManaged(bannerPath);
            throw failure;
        }
        if (previous != null && !previous.equals(bannerPath)) media.deleteManaged(previous);
        audit.record(admin.getExternalId(), "product_banner_uploaded", "product", productId, Map.of());
        return updated;
    }

    @DeleteMapping("/{productId}/banner")
    public Object removeBanner(@PathVariable String productId) {
        var admin = currentUser.requireAdmin();
        Map<String,Object> before = products.adminGet(productId);
        Object removed = products.adminRemoveBanner(productId);
        media.deleteManaged(before.get("banner_url") == null ? null : String.valueOf(before.get("banner_url")));
        audit.record(admin.getExternalId(), "product_banner_removed", "product", productId, Map.of());
        return removed;
    }

    /** Permanently deletes a release and its uploaded package file. */
    @DeleteMapping("/{productId}/releases/{version}")
    public Object deleteRelease(@PathVariable String productId, @PathVariable String version) {
        var admin = currentUser.requireAdmin();
        Object deleted = products.adminDeleteRelease(productId, version, path -> {
            try {
                if (path != null && !path.isBlank()) {
                    java.nio.file.Files.deleteIfExists(java.nio.file.Path.of(path).toAbsolutePath().normalize());
                }
            } catch (Exception ignored) { }
        });
        audit.record(admin.getExternalId(), "release_deleted", "release", productId + ":" + version, Map.of());
        return deleted;
    }

    private static String str(Object value) {
        if (value == null) {
            return null;
        }
        String s = String.valueOf(value).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        return s;
    }

    private static String sha256Of(Path path) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}