package de.campusshop.dispatch.repository;

import de.campusshop.dispatch.config.DispatchProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class S3ManifestArchiveTest {

    @Mock
    private S3Client s3;

    private S3ManifestArchive manifestArchive;

    private final String key = "manifests/9c8b7a65-4d3e-4f21-9a0b-1c2d3e4f5a6b/1f2e3d4c-5b6a-4789-8abc-def012345678.json";
    private final byte[] raw = "{\"carrierInternalNotes\":\"keep me\"}".getBytes();

    @BeforeEach
    void setUp() {
        manifestArchive = new S3ManifestArchive(s3,
                new DispatchProperties(new DispatchProperties.Archive("campusshop-dispatch-manifests"), null, null));
    }

    @Test
    void archiveStoresTheExactBytesAsJson() throws IOException {
        manifestArchive.archive(key, raw);

        ArgumentCaptor<PutObjectRequest> request = ArgumentCaptor.forClass(PutObjectRequest.class);
        ArgumentCaptor<RequestBody> body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3).putObject(request.capture(), body.capture());

        assertEquals("campusshop-dispatch-manifests", request.getValue().bucket());
        assertEquals(key, request.getValue().key());
        assertEquals("application/json", request.getValue().contentType());
        assertArrayEquals(raw, body.getValue().contentStreamProvider().newStream().readAllBytes());
    }

    @Test
    void fetchReturnsTheStoredBytes() {
        when(s3.getObjectAsBytes(any(GetObjectRequest.class)))
                .thenReturn(ResponseBytes.fromByteArray(GetObjectResponse.builder().build(), raw));

        assertArrayEquals(raw, manifestArchive.fetch(key).orElseThrow());
    }

    @Test
    void fetchReturnsEmptyForAMissingKey() {
        when(s3.getObjectAsBytes(any(GetObjectRequest.class))).thenThrow(NoSuchKeyException.builder().build());

        assertTrue(manifestArchive.fetch(key).isEmpty());
    }

    @Test
    void removeDeletesTheObject() {
        manifestArchive.remove(key);

        ArgumentCaptor<DeleteObjectRequest> captor = ArgumentCaptor.forClass(DeleteObjectRequest.class);
        verify(s3).deleteObject(captor.capture());
        assertEquals(key, captor.getValue().key());
    }
}