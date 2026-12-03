package se.kommunfix.storage;

/** An image stored in object storage. The key is a random UUID, never the original filename. */
public record StoredImage(String objectKey, String bucket, String contentType, long size) {}
