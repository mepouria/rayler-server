package com.rayler.download;

import com.rayler.domain.license.License;
import com.rayler.domain.license.DeviceFingerprintRepository;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.license.LicenseMemberRepository;
import com.rayler.domain.license.LicenseActivation;
import com.rayler.domain.license.LicenseActivationRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRelease;
import com.rayler.domain.product.ProductReleaseRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ConflictException;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.LicenseException;
import com.rayler.exception.NotFoundException;
import com.rayler.license.LicenseService;
import com.rayler.license.token.LicenseJwtService;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import ir.mira.cache.Cache;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Locale;
import java.util.List;
import java.util.ArrayList;
import java.time.temporal.ChronoUnit;

@Service
public class DownloadService {

    private final ProductRepository products;
    private final UserRepository users;
    private final ProductReleaseRepository releases;
    private final LicenseRepository licenses;
    private final DeviceFingerprintRepository devices;
    private final LicenseMemberRepository members;
    private final LicenseActivationRepository activations;
    private final LicenseService licenseService;
    private final Cache cache;
    private final LicenseJwtService manifestSigner;
    private final JsonMapper jsonMapper;
    private final int downloadUrlTtlSeconds;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };
    private final SecureRandom random = new SecureRandom();

    public DownloadService(
            ProductRepository products,
            UserRepository users,
            ProductReleaseRepository releases,
            LicenseRepository licenses,
            DeviceFingerprintRepository devices,
            LicenseMemberRepository members,
            LicenseActivationRepository activations,
            LicenseService licenseService,
            Cache cache,
            LicenseJwtService manifestSigner,
            JsonMapper jsonMapper,
            @Value("${rayler.download.url-ttl-seconds:300}") int downloadUrlTtlSeconds
    ) {
        this.products = products;
        this.users = users;
        this.releases = releases;
        this.licenses = licenses;
        this.devices = devices;
        this.members = members;
        this.activations = activations;
        this.licenseService = licenseService;
        this.cache = cache;
        this.manifestSigner = manifestSigner;
        this.jsonMapper = jsonMapper;
        if (downloadUrlTtlSeconds < 1) {
            throw new IllegalArgumentException("Download URL TTL must be at least 1 second");
        }
        this.downloadUrlTtlSeconds = downloadUrlTtlSeconds;
    }


    @Transactional
    public Map<String, Object> requestDownload(
            String productCode,
            String version,
            String hwid,
            Long userId,
            String purpose
    ) {
        if (productCode == null || !productCode.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new NotFoundException("invalid_product_id");
        }
        if (version == null || !(version.matches("[A-Za-z0-9][A-Za-z0-9._+-]{0,31}") || "latest".equalsIgnoreCase(version))) {
            throw new NotFoundException("invalid_version");
        }

        User account = users.findById(userId)
                .filter(u -> "active".equals(u.getStatus()))
                .orElseThrow(() -> new ForbiddenException("account_not_active"));
        boolean launcherDownload = "__launcher__".equals(productCode);
        String normalizedPurpose = purpose == null || purpose.isBlank() ? "website" : purpose.trim().toLowerCase(Locale.ROOT);
        if (!List.of("website", "launcher_update").contains(normalizedPurpose)) {
            throw new IllegalArgumentException("invalid_download_purpose");
        }
        if (!launcherDownload && "launcher_update".equals(normalizedPurpose)) {
            throw new ForbiddenException("download_purpose_not_allowed");
        }

        Product product = products.findByCode(productCode)
                .orElseThrow(() -> new NotFoundException("product_not_found"));
        if (!launcherDownload && !"active".equals(product.getStatus())) {
            throw new NotFoundException("product_not_found");
        }

        // "latest" resolves to the highest published stable release: clients that
        // ask for the latest version never need to know the version list.
        ProductRelease release;
        if ("latest".equalsIgnoreCase(version)) {
            release = releases.findByProductIdAndStatusInAndChannelOrderByPublishedAtDesc(
                            product.getId(), List.of("published"), "stable").stream()
                    .max(java.util.Comparator.comparing(ProductRelease::getReleaseVersion, this::compareVersions))
                    .orElseThrow(() -> new NotFoundException("release_not_available"));
        } else {
            release = releases.findByProductIdAndReleaseVersionAndChannel(
                            product.getId(), version, "stable")
                    .filter(r -> List.of("published", "deprecated").contains(r.getStatus()))
                    .orElseThrow(() -> new NotFoundException("release_not_available"));
        }

        Map<String, Object> manifest = validateReleaseManifest(product, release);

        Map<String, Object> tokenPayload = new LinkedHashMap<>();
        tokenPayload.put("releaseId", release.getId());
        tokenPayload.put("userId", account.getUserId());
        tokenPayload.put("tokenType", launcherDownload ? "launcher" : "product");
        tokenPayload.put("purpose", normalizedPurpose);

        if (!launcherDownload) {
            if (hwid == null || hwid.trim().length() < 16 || hwid.trim().length() > 128) {
                throw new LicenseException("invalid_hwid");
            }
            String fingerprintHash = hashHwid(hwid);
            var device = devices.findByFingerprintHash(fingerprintHash)
                    .orElseThrow(() -> new LicenseException("device_not_bound"));

            Map<Long, License> accessibleLicenses = new LinkedHashMap<>();
            licenses.findByOwnerUserIdAndProductId(userId, product.getId())
                    .forEach(license -> accessibleLicenses.put(license.getId(), license));
            members.findByUserIdAndStatus(userId, "active").stream()
                    .map(member -> licenses.findById(member.getLicenseId()).orElse(null))
                    .filter(java.util.Objects::nonNull)
                    .filter(license -> product.getId().equals(license.getProductId()))
                    .forEach(license -> accessibleLicenses.putIfAbsent(license.getId(), license));

            License selectedLicense = null;
            LicenseActivation selectedActivation = null;
            for (License candidate : accessibleLicenses.values()) {
                if (!"active".equals(candidate.getStatus())) continue;
                if (candidate.getStartsAt() != null && candidate.getStartsAt().isAfter(Instant.now())) continue;
                if (candidate.getExpiresAt() != null && !candidate.getExpiresAt().isAfter(Instant.now())) continue;
                var activeActivation = activations.findByLicenseIdAndDeviceIdAndMemberUserIdAndStatus(
                        candidate.getId(), device.getId(), userId, "active");
                if (activeActivation.isPresent()) {
                    selectedLicense = candidate;
                    selectedActivation = activeActivation.get();
                    break;
                }
            }
            if (selectedLicense == null || selectedActivation == null) {
                throw new LicenseException("license_activation_required");
            }
            licenseService.assertCanAccess(selectedLicense, userId);
            tokenPayload.put("licenseId", selectedLicense.getId());
            tokenPayload.put("deviceId", device.getId());
            tokenPayload.put("activationId", selectedActivation.getId());
            tokenPayload.put("hwid", hwid);
        }

        String token = randomToken();
        cache.put("dl:" + token, tokenPayload, Duration.ofSeconds(downloadUrlTtlSeconds));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("manifest", manifest);
        body.put("signature", release.getManifestSignature());
        // The launcher's ZIP is an internal update artifact. It is only issued
        // to the authenticated launcher update client, never to the public site.
        if (!launcherDownload || "launcher_update".equals(normalizedPurpose)) {
            body.put("download_url", "/v1/download/file?token=" + token);
        }
        // Windows setup installer (optional, uploaded alongside the zip release):
        // the website offers it as the primary download for new users.
        if (launcherDownload && manifest.get("setup_path") != null) {
            Path setupCandidate = Path.of(String.valueOf(manifest.get("setup_path"))).toAbsolutePath().normalize();
            if (Files.isRegularFile(setupCandidate)) {
                body.put("setup_download_url", "/v1/download/setup?token=" + token);
                if (manifest.get("setup_size") instanceof Number setupSize) {
                    body.put("setup_size", setupSize.longValue());
                }
                if (manifest.get("setup_sha256") != null) {
                    body.put("setup_sha256", String.valueOf(manifest.get("setup_sha256")));
                }
            }
        }
        // MSI fallback installer: the burn-bootstrapper exe can close instantly
        // with no message when Windows Installer refuses the package (same
        // version installed, another install in progress...). A double-clicked
        // MSI always shows the real error dialog, so the website offers it as
        // the second option.
        if (launcherDownload && manifest.get("setup_msi_path") != null) {
            Path msiCandidate = Path.of(String.valueOf(manifest.get("setup_msi_path"))).toAbsolutePath().normalize();
            if (Files.isRegularFile(msiCandidate)) {
                body.put("setup_msi_download_url", "/v1/download/setup-msi?token=" + token);
                if (manifest.get("setup_msi_size") instanceof Number msiSize) {
                    body.put("setup_msi_size", msiSize.longValue());
                }
                if (manifest.get("setup_msi_sha256") != null) {
                    body.put("setup_msi_sha256", String.valueOf(manifest.get("setup_msi_sha256")));
                }
            }
        }
        body.put("expires_at", Instant.now().plusSeconds(downloadUrlTtlSeconds).toString());
        return body;
    }

    /** A resolved download artifact: the file resource plus a friendly client-side filename. */
    public record DownloadedFile(Resource resource, String filename) {
    }

    /** Validated download token: payload + resolved release/product + token type. */
    private record TokenContext(Map<String, Object> payload, ProductRelease release,
                                Product product, boolean launcherDownload) {
    }

    /** Shared token validation for /file and /setup downloads. */
    private TokenContext resolveToken(String token, Long userId) {
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = cache.get("dl:" + token, Map.class)
                .orElseThrow(() -> new ForbiddenException("download_token_invalid"));

        if (userId != null && payload.get("userId") != null
                && !userId.equals(((Number) payload.get("userId")).longValue())) {
            throw new ForbiddenException("download_token_invalid");
        }

        Long releaseId = ((Number) payload.get("releaseId")).longValue();
        ProductRelease release = releases.findById(releaseId)
                .orElseThrow(() -> new NotFoundException("release_not_found"));
        if (!List.of("published", "deprecated").contains(release.getStatus())) {
            throw new ForbiddenException("release_not_available");
        }
        Long tokenUserId = ((Number) payload.get("userId")).longValue();
        users.findById(tokenUserId).filter(u -> "active".equals(u.getStatus()))
                .orElseThrow(() -> new ForbiddenException("download_access_revoked"));

        boolean launcherDownload = "launcher".equals(String.valueOf(payload.get("tokenType")));
        String purpose = String.valueOf(payload.getOrDefault("purpose", "website"));
        if (launcherDownload && "website".equals(purpose) && "file".equals(String.valueOf(payload.get("artifact")))) {
            throw new ForbiddenException("launcher_package_is_update_only");
        }
        Product releaseProduct = products.findById(release.getProductId())
                .orElseThrow(() -> new NotFoundException("product_not_found"));
        if (launcherDownload) {
            if (!"__launcher__".equals(releaseProduct.getCode())) {
                throw new ForbiddenException("download_token_invalid");
            }
        } else {
            if (!"active".equals(releaseProduct.getStatus())) {
                throw new ForbiddenException("download_access_revoked");
            }
            Long licenseId = ((Number) payload.get("licenseId")).longValue();
            License license = licenses.findById(licenseId)
                    .orElseThrow(() -> new ForbiddenException("download_access_revoked"));
            if (!java.util.Objects.equals(license.getProductId(), release.getProductId())
                    || !"active".equals(license.getStatus())
                    || (license.getStartsAt() != null && license.getStartsAt().isAfter(Instant.now()))
                    || (license.getExpiresAt() != null && !license.getExpiresAt().isAfter(Instant.now()))) {
                throw new ForbiddenException("download_access_revoked");
            }
            licenseService.assertCanAccess(license, tokenUserId);
            String hwid = String.valueOf(payload.get("hwid"));
            String fingerprintHash = hashHwid(hwid);
            var device = devices.findByFingerprintHash(fingerprintHash)
                    .orElseThrow(() -> new ForbiddenException("download_access_revoked"));
            Long activationId = ((Number) payload.get("activationId")).longValue();
            activations.findByIdAndLicenseId(activationId, licenseId)
                    .filter(a -> "active".equals(a.getStatus()))
                    .filter(a -> a.getDeviceId().equals(device.getId()))
                    .filter(a -> java.util.Objects.equals(a.getMemberUserId(), tokenUserId))
                    .orElseThrow(() -> new ForbiddenException("download_access_revoked"));
        }
        return new TokenContext(payload, release, releaseProduct, launcherDownload);
    }

    public DownloadedFile openFile(String token, Long userId) {
        TokenContext ctx = resolveToken(token, userId);
        ProductRelease release = ctx.release();
        Product releaseProduct = ctx.product();
        if (ctx.launcherDownload() && !"launcher_update".equals(String.valueOf(ctx.payload().get("purpose")))) {
            throw new ForbiddenException("launcher_package_is_update_only");
        }
        validateReleaseManifest(releaseProduct, release);

        Path path = Path.of(release.getPackagePath()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) throw new NotFoundException("package_file_missing");
        try {
            if (Files.size(path) != release.getPackageSize()
                    || !sha256Of(path).equalsIgnoreCase(release.getPackageSha256())) {
                throw new ForbiddenException("package_integrity_check_failed");
            }
        } catch (ForbiddenException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ForbiddenException("package_integrity_check_failed");
        }
        // Browsers use the Content-Disposition filename; give users a real name
        // (e.g. RaylerLauncher-1.4.0-windows-x64.zip) instead of a generic one.
        String fileName = ctx.launcherDownload()
                ? "RaylerLauncher-" + release.getReleaseVersion() + "-windows-x64.zip"
                : releaseProduct.getCode() + "-" + release.getReleaseVersion() + ".zip";
        return new DownloadedFile(new FileSystemResource(path), fileName);
    }

    /** Streams the optional Windows setup installer attached to a launcher release. */
    public DownloadedFile openSetupFile(String token, Long userId) {
        return openSetupArtifact(token, userId, "setup");
    }

    /** Streams the optional MSI fallback installer attached to a launcher release. */
    public DownloadedFile openSetupMsiFile(String token, Long userId) {
        return openSetupArtifact(token, userId, "setup_msi");
    }

    /** Shared integrity-checked streaming for the setup exe / setup MSI artifacts. */
    private DownloadedFile openSetupArtifact(String token, Long userId, String fieldPrefix) {
        TokenContext ctx = resolveToken(token, userId);
        if (!ctx.launcherDownload()) throw new ForbiddenException("download_token_invalid");
        Map<String, Object> manifest = validateReleaseManifest(ctx.product(), ctx.release());

        String pathKey = fieldPrefix + "_path";
        String shaKey = fieldPrefix + "_sha256";
        String sizeKey = fieldPrefix + "_size";
        String extension = fieldPrefix.equals("setup_msi") ? ".msi" : ".exe";
        Object setupPath = manifest.get(pathKey);
        Object setupSha = manifest.get(shaKey);
        Object setupSize = manifest.get(sizeKey);
        if (setupPath == null || setupSha == null || !(setupSize instanceof Number expectedSize)) {
            throw new NotFoundException("setup_not_available");
        }
        Path path = Path.of(String.valueOf(setupPath)).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) throw new NotFoundException("setup_file_missing");
        try {
            if (Files.size(path) != expectedSize.longValue()
                    || !sha256Of(path).equalsIgnoreCase(String.valueOf(setupSha))) {
                throw new ForbiddenException("package_integrity_check_failed");
            }
        } catch (ForbiddenException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ForbiddenException("package_integrity_check_failed");
        }
        String fileName = "Rayler-Setup-" + ctx.release().getReleaseVersion() + "-windows-x64" + extension;
        return new DownloadedFile(new FileSystemResource(path), fileName);
    }

    @Transactional
    public Map<String, Object> adminPublishRelease(
            Long productId,
            String version,
            String packagePath,
            String manifestJson,
            String channel
    ) {
        return adminPublishRelease(productId, version, packagePath, manifestJson, channel, null);
    }

    @Transactional
    public Map<String, Object> adminPublishRelease(
            Long productId,
            String version,
            String packagePath,
            String manifestJson,
            String channel,
            String minLauncherVersion
    ) {
        products.findById(productId).orElseThrow(() -> new NotFoundException("product_not_found"));

        if (version == null || version.isBlank()) {
            throw new ConflictException("version_required");
        }
        if (packagePath == null || packagePath.isBlank()) {
            throw new ConflictException("packagePath_required");
        }

        Path path = Path.of(packagePath).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            throw new NotFoundException("package_file_missing");
        }

        final long size;
        final String sha256;
        try {
            size = Files.size(path);
            sha256 = sha256Of(path);
        } catch (Exception e) {
            throw new ConflictException("package_read_failed:" + e.getMessage());
        }

        String resolvedChannel = channel == null || channel.isBlank() ? "stable" : channel;
        if (releases.findByProductIdAndReleaseVersionAndChannel(productId, version, resolvedChannel).isPresent()) {
            throw new ConflictException("version_exists");
        }

        ProductRelease release = releases.save(ProductRelease.builder()
                .productId(productId)
                .releaseVersion(version)
                .status("draft")
                .packagePath(path.toString())
                .packageSha256(sha256)
                .packageSize(size)
                .minLauncherVersion(minLauncherVersion)
                .publishedAt(null)
                .channel(resolvedChannel)
                .build());

        Map<String, Object> manifest = buildManifest(manifestJson, productId, release, size, sha256);
        if (minLauncherVersion != null && !minLauncherVersion.isBlank()) {
            manifest.put("min_launcher_version", minLauncherVersion);
        }
        String signature = manifestSigner.signManifest(manifest);
        try {
            release.setManifestJson(jsonMapper.writeValueAsString(manifest));
        } catch (Exception ex) {
            throw new ConflictException("manifest_serialization_failed");
        }
        release.setManifestSignature(signature);
        release.setStatus("published");
        release.setPublishedAt(Instant.now());
        release = releases.save(release);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", release.getExternalId());
        m.put("release_id", release.getExternalId());
        m.put("database_id", release.getId());
        m.put("version", release.getReleaseVersion());
        m.put("status", release.getStatus());
        m.put("packagePath", release.getPackagePath());
        m.put("packageSha256", release.getPackageSha256());
        m.put("packageSize", release.getPackageSize());
        m.put("channel", release.getChannel());
        m.put("manifest", manifest);
        m.put("signature", signature);
        return m;
    }


    private Map<String, Object> validateReleaseManifest(Product product, ProductRelease release) {
        Map<String, Object> manifest = parseManifest(release.getManifestJson());
        if (!manifestSigner.verifyManifest(manifest, release.getManifestSignature()))
            throw new ForbiddenException("manifest_signature_invalid");
        if (!product.getCode().equals(manifest.get("product_id")))
            throw new ForbiddenException("manifest_product_mismatch");
        if (!release.getReleaseVersion().equals(manifest.get("version")))
            throw new ForbiddenException("manifest_version_mismatch");
        if (!release.getPackageSha256().equalsIgnoreCase(String.valueOf(manifest.get("package_sha256"))))
            throw new ForbiddenException("manifest_package_hash_mismatch");
        if (!(manifest.get("package_size") instanceof Number manifestSize)
                || manifestSize.longValue() != release.getPackageSize())
            throw new ForbiddenException("manifest_package_size_mismatch");
        Object manifestExpiry = manifest.get("expires_at");
        if (manifestExpiry instanceof String expiry) {
            try {
                if (!Instant.parse(expiry).isAfter(Instant.now())) {
                    throw new ForbiddenException("manifest_expired");
                }
            } catch (java.time.format.DateTimeParseException invalidExpiry) {
                throw new ForbiddenException("manifest_expiry_invalid");
            }
        } else {
            throw new ForbiddenException("manifest_expiry_missing");
        }
        return manifest;
    }

    /** Compares dotted release versions numerically segment by segment; used to resolve "latest". */
    private int compareVersions(String a, String b) {
        String[] aa = a.split("[.+_-]", -1);
        String[] bb = b.split("[.+_-]", -1);
        for (int i = 0; i < Math.max(aa.length, bb.length); i++) {
            String x = i < aa.length ? aa[i] : "0";
            String y = i < bb.length ? bb[i] : "0";
            int cmp;
            if (x.matches("\\d+") && y.matches("\\d+")) {
                try { cmp = Long.compare(Long.parseLong(x), Long.parseLong(y)); }
                catch (NumberFormatException ex) { cmp = x.compareToIgnoreCase(y); }
            } else cmp = x.compareToIgnoreCase(y);
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private String hashHwid(String raw) {
        if (raw == null) throw new LicenseException("invalid_hwid");
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() < 16 || normalized.length() > 128) {
            throw new LicenseException("invalid_hwid");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private Map<String, Object> parseManifest(String json) {
        try {
            return jsonMapper.readValue(json, MAP_TYPE);
        } catch (Exception ex) {
            throw new ForbiddenException("manifest_invalid");
        }
    }

    private Map<String, Object> buildManifest(String suppliedJson, Long productId,
                                              ProductRelease release, long size, String sha256) {
        Map<String, Object> manifest = new LinkedHashMap<>();
        if (suppliedJson != null && !suppliedJson.isBlank()) {
            try {
                manifest.putAll(jsonMapper.readValue(suppliedJson, MAP_TYPE));
            } catch (Exception ex) {
                throw new ConflictException("manifest_json_invalid");
            }
        }
        Product product = products.findById(productId)
                .orElseThrow(() -> new NotFoundException("product_not_found"));
        Instant now = Instant.now();
        manifest.put("schema_version", 1);
        manifest.put("product_id", product.getCode());
        manifest.put("release_id", release.getExternalId());
        manifest.put("version", release.getReleaseVersion());
        manifest.put("channel", release.getChannel());
        manifest.putIfAbsent("platform", "windows");
        manifest.putIfAbsent("architecture", "x64");
        manifest.putIfAbsent("min_launcher_version", "1.0.0");
        Object files = manifest.get("files");
        if (files instanceof List<?> fileList) {
            List<Map<String, Object>> sortedFiles = new ArrayList<>();
            for (Object item : fileList) {
                if (!(item instanceof Map<?, ?> raw)) {
                    throw new ConflictException("manifest_files_invalid");
                }
                Map<String, Object> file = new LinkedHashMap<>();
                raw.forEach((k, v) -> file.put(String.valueOf(k), v));
                Object rawPath = file.get("path");

                if (rawPath == null) {
                    throw new ConflictException("manifest_file_path_required");
                }

                String filePath = String.valueOf(rawPath)
                        .trim()
                        .replace('\\', '/');

                if (filePath.isBlank() || filePath.startsWith("/") || filePath.endsWith("/")) {
                    throw new ConflictException("manifest_file_path_empty");
                }

                file.put("path", filePath);

                sortedFiles.add(file);
            }
            sortedFiles.sort(java.util.Comparator.comparing(f -> String.valueOf(f.get("path"))));
            manifest.put("files", sortedFiles);
        } else {
            manifest.put("files", List.of());
        }
        manifest.putIfAbsent("driver_required", false);
        manifest.put("package_size", size);
        manifest.put("package_sha256", sha256);
        manifest.put("issued_at", now.toString());
        manifest.put("expires_at", now.plus(365, ChronoUnit.DAYS).toString());
        return manifest;
    }

    private static String sha256Of(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(path)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                md.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private String randomToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}