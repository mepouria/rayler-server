package com.rayler.license.token;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import com.rayler.domain.license.DeviceFingerprint;
import com.rayler.domain.license.License;
import com.rayler.domain.license.LicenseActivation;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Ed25519 license JWT implementation compatible with the Python launcher.
 * This deliberately lives in Rayler rather than MIRA because the current MIRA
 * JJWT engine is RSA/RS256-only. Account access tokens can continue using MIRA.
 */
@Service
public class LicenseJwtService {

    private static final Logger log = LoggerFactory.getLogger(LicenseJwtService.class);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() { };
    /** Explicit Spring resource locations only — a single-letter Windows drive (C:/…) must NOT match. */
    private static final Pattern RESOURCE_PREFIX = Pattern.compile("^(classpath|file|https?)\\s*:", Pattern.CASE_INSENSITIVE);
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();

    private final JsonMapper objectMapper;
    private final ResourceLoader resourceLoader;
    private final UserRepository users;
    private final String privateKeyLocation;
    private final String publicKeyLocation;
    private final long graceDays;

    private volatile PrivateKey privateKey;
    private volatile PublicKey publicKey;
    private volatile String publicKeyPem;

    public LicenseJwtService(
            JsonMapper objectMapper,
            ResourceLoader resourceLoader,
            UserRepository users,
            @Value("${rayler.license.jwt.private-key-location:}") String privateKeyLocation,
            @Value("${rayler.license.jwt.public-key-location:}") String publicKeyLocation,
            @Value("${rayler.license.jwt.grace-days:7}") long graceDays
    ) {
        this.objectMapper = objectMapper;
        this.resourceLoader = resourceLoader;
        this.users = users;
        this.privateKeyLocation = privateKeyLocation;
        this.publicKeyLocation = publicKeyLocation;
        this.graceDays = Math.max(1, graceDays);
    }

    /** Fails the flow at sign-time, but says it clearly at startup too. */
    @PostConstruct
    void warnIfSigningKeyMissing() {
        if (privateKeyLocation == null || privateKeyLocation.isBlank()) {
            log.warn("Ed25519 license signing key is NOT configured (RAYLER_LICENSE_PRIVATE_KEY_LOCATION is unset). "
                    + "Release publishing and license activation will fail until it points to a PKCS#8 PEM file.");
        } else {
            log.info("License signing key location: {}", privateKeyLocation);
        }
    }

    public String issue(License license, String productCode, DeviceFingerprint device, LicenseActivation activation, User member) {
        ensurePrivateKeyLoaded();
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(graceDays * 24 * 60 * 60);
        if (license.getExpiresAt() != null && license.getExpiresAt().isBefore(expiresAt)) {
            expiresAt = license.getExpiresAt();
        }

        Map<String, Object> claims = new LinkedHashMap<>();
        String memberId = publicId(member.getExternalId(), member.getUserId());
        String ownerId = license.getOwnerUserId() == null ? "" : users.findById(license.getOwnerUserId())
                .map(owner -> publicId(owner.getExternalId(), owner.getUserId()))
                .orElse(String.valueOf(license.getOwnerUserId()));
        claims.put("sub", memberId);
        claims.put("owner", ownerId);
        claims.put("member", memberId);
        claims.put("lic", publicId(license.getExternalId(), license.getId()));
        claims.put("dev", publicId(device.getExternalId(), device.getId()));
        claims.put("act", publicId(activation.getExternalId(), activation.getId()));
        claims.put("fp", device.getFingerprintHash());
        claims.put("product", productCode);
        claims.put("type", "license");
        List<String> licenseFeatures = parseFeatures(license.getFeaturesJson());
        claims.put("features", licenseFeatures);
        // an empty feature list means this license grants every feature
        claims.put("full_access", licenseFeatures.isEmpty());
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", expiresAt.getEpochSecond());
        claims.put("jti", UUID.randomUUID().toString().replace("-", ""));

        try {
            String header = URL_ENCODER.encodeToString(objectMapper.writeValueAsBytes(
                    Map.of("alg", "EdDSA", "typ", "JWT")));
            String payload = URL_ENCODER.encodeToString(objectMapper.writeValueAsBytes(claims));
            String signingInput = header + "." + payload;

            Signature signer = Signature.getInstance("Ed25519");
            signer.initSign(privateKey);
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            String signature = URL_ENCODER.encodeToString(signer.sign());
            return signingInput + "." + signature;
        } catch (Exception ex) {
            throw new IllegalStateException("license_token_signing_failed", ex);
        }
    }

    /** Signs a canonical manifest using the same Ed25519 key trusted by the launcher.
     * The token shape intentionally matches Python app.manifests.sign_manifest.
     */
    public String signManifest(Map<String, Object> manifest) {
        ensurePrivateKeyLoaded();
        try {
            String canonical = objectMapper.writeValueAsString(sortRecursively(
                    manifest.entrySet().stream()
                            .filter(e -> !"signature".equals(e.getKey()))
                            .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
            ));
            Map<String, Object> header = Map.of("alg", "EdDSA", "typ", "JWT");
            Map<String, Object> payload = Map.of("manifest", canonical);
            String encodedHeader = URL_ENCODER.encodeToString(objectMapper.writeValueAsBytes(header));
            String encodedPayload = URL_ENCODER.encodeToString(objectMapper.writeValueAsBytes(payload));
            String signingInput = encodedHeader + "." + encodedPayload;
            Signature signer = Signature.getInstance("Ed25519");
            signer.initSign(privateKey);
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + URL_ENCODER.encodeToString(signer.sign());
        } catch (Exception ex) {
            throw new IllegalStateException("manifest_signing_failed", ex);
        }
    }

    private static Object sortRecursively(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new java.util.TreeMap<>();
            map.forEach((k, v) -> sorted.put(String.valueOf(k), sortRecursively(v)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(LicenseJwtService::sortRecursively).toList();
        }
        return value;
    }

    public boolean verifyManifest(Map<String, Object> manifest, String compactSignature) {
        if (manifest == null || compactSignature == null || compactSignature.isBlank()) return false;
        ensurePublicKeyLoaded();
        try {
            String[] parts = compactSignature.split("\\.", -1);
            if (parts.length != 3) return false;
            Map<String, Object> header = objectMapper.readValue(URL_DECODER.decode(parts[0]), MAP_TYPE);
            if (!"EdDSA".equals(header.get("alg"))) return false;
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(publicKey);
            verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!verifier.verify(URL_DECODER.decode(parts[2]))) return false;
            Map<String, Object> payload = objectMapper.readValue(URL_DECODER.decode(parts[1]), MAP_TYPE);
            Object signed = payload.get("manifest");
            if (!(signed instanceof String)) return false;
            String canonical = objectMapper.writeValueAsString(sortRecursively(
                    manifest.entrySet().stream()
                            .filter(e -> !"signature".equals(e.getKey()))
                            .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
            ));
            return canonical.equals(signed);
        } catch (Exception ex) {
            return false;
        }
    }

    /** Verifies the signature and token type. Expiration can be ignored only for heartbeat renewal. */
    public Optional<Map<String, Object>> verify(String rawToken, boolean verifyExpiration) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 16_384) {
            return Optional.empty();
        }
        ensurePublicKeyLoaded();
        try {
            String[] parts = rawToken.split("\\.", -1);
            if (parts.length != 3) return Optional.empty();

            Map<String, Object> header = objectMapper.readValue(URL_DECODER.decode(parts[0]), MAP_TYPE);
            if (!"EdDSA".equals(header.get("alg"))
                    || (header.containsKey("typ") && !"JWT".equals(header.get("typ")))) {
                return Optional.empty();
            }

            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(publicKey);
            verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!verifier.verify(URL_DECODER.decode(parts[2]))) return Optional.empty();

            Map<String, Object> claims = objectMapper.readValue(URL_DECODER.decode(parts[1]), MAP_TYPE);
            if (!"license".equals(claims.get("type"))) return Optional.empty();
            if (isBlank(claims.get("lic")) || isBlank(claims.get("dev"))
                    || isBlank(claims.get("product")) || isBlank(claims.get("fp"))) {
                return Optional.empty();
            }
            Object exp = claims.get("exp");
            if (!(exp instanceof Number number)) return Optional.empty();
            if (verifyExpiration && number.longValue() <= Instant.now().getEpochSecond()) {
                return Optional.empty();
            }
            return Optional.of(claims);
        } catch (Exception ignored) {
            return Optional.empty();
        }
    }

    public String publicKeyPem() {
        ensurePublicKeyLoaded();
        return publicKeyPem;
    }

    private synchronized void ensurePrivateKeyLoaded() {
        if (privateKey != null) return;
        if (privateKeyLocation == null || privateKeyLocation.isBlank()) {
            throw new IllegalStateException(
                    "Ed25519 signing key is not configured. Set RAYLER_LICENSE_PRIVATE_KEY_LOCATION.");
        }
        try {
            String privatePem = readResource(privateKeyLocation);
            KeyFactory factory = KeyFactory.getInstance("Ed25519");
            privateKey = factory.generatePrivate(
                    new PKCS8EncodedKeySpec(decodePem(privatePem, "PRIVATE KEY")));
            ensurePublicKeyLoaded();
            verifyKeyPair();
        } catch (Exception ex) {
            privateKey = null;
            throw new IllegalStateException("Unable to load Ed25519 license signing key", ex);
        }
    }

    private synchronized void ensurePublicKeyLoaded() {
        if (publicKey != null) return;
        if (publicKeyLocation == null || publicKeyLocation.isBlank()) {
            throw new IllegalStateException(
                    "Ed25519 verification key is not configured. Set RAYLER_LICENSE_PUBLIC_KEY_LOCATION.");
        }
        try {
            String publicPem = readResource(publicKeyLocation);
            publicKey = KeyFactory.getInstance("Ed25519").generatePublic(
                    new X509EncodedKeySpec(decodePem(publicPem, "PUBLIC KEY")));
            publicKeyPem = publicPem;
        } catch (Exception ex) {
            publicKey = null;
            throw new IllegalStateException("Unable to load Ed25519 license verification key", ex);
        }
    }


    private void verifyKeyPair() throws Exception {
        byte[] challenge = "rayler-ed25519-key-pair-check".getBytes(StandardCharsets.US_ASCII);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(challenge);
        byte[] signature = signer.sign();

        Signature verifier = Signature.getInstance("Ed25519");
        verifier.initVerify(publicKey);
        verifier.update(challenge);
        if (!verifier.verify(signature)) {
            throw new IllegalStateException("Configured Ed25519 private and public keys do not match");
        }
    }

    private String readResource(String location) throws Exception {
        if (RESOURCE_PREFIX.matcher(location).find()) {
            // explicit Spring resource location (classpath:, file:, http/https)
            Resource resource = resourceLoader.getResource(location);
            try (InputStream input = resource.getInputStream()) {
                return new String(input.readAllBytes(), StandardCharsets.US_ASCII);
            }
        }
        // bare path: filesystem first — this is what makes C:/secrets/… work
        // (Spring's servlet loader would otherwise treat it as webapp-relative)
        Path plain = Path.of(location);
        if (Files.isRegularFile(plain)) {
            return Files.readString(plain, StandardCharsets.US_ASCII);
        }
        // bare relative name — fall back to the classpath
        Resource resource = resourceLoader.getResource(ResourceLoader.CLASSPATH_URL_PREFIX + location);
        try (InputStream input = resource.getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.US_ASCII);
        }
    }

    private static byte[] decodePem(String pem, String label) {
        String begin = "-----BEGIN " + label + "-----";
        String end = "-----END " + label + "-----";
        String encoded = pem.replace(begin, "").replace(end, "").replaceAll("\\s", "");
        return Base64.getDecoder().decode(encoded);
    }

    private static boolean isBlank(Object value) {
        return value == null || value.toString().isBlank();
    }

    private static String publicId(String externalId, Long internalId) {
        return externalId == null || externalId.isBlank() ? String.valueOf(internalId) : externalId;
    }

    private List<String> parseFeatures(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            List<?> values = objectMapper.readValue(raw, List.class);
            return values.stream()
                    .filter(String.class::isInstance)
                    .map(String.class::cast)
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .distinct()
                    .toList();
        } catch (Exception ignored) {
            return List.of();
        }
    }

}
