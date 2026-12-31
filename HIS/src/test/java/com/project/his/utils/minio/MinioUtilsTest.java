package com.project.his.utils.minio;

import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.SetBucketPolicyArgs;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * MinioUtils 单元测试（Mock MinioClient，不依赖真实 MinIO 服务）
 */
@ExtendWith(MockitoExtension.class)
class MinioUtilsTest {

    private static final String BUCKET = "his-user-avatars";

    @Mock
    private MinioClient minioClient;

    @InjectMocks
    private MinioUtils minioUtils;

    @Test
    @DisplayName("桶存在性检查透传给 MinioClient")
    void isBucketExists_delegatesToClient() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        assertTrue(minioUtils.isBucketExists(BUCKET));
        verify(minioClient).bucketExists(any(BucketExistsArgs.class));
    }

    @Test
    @DisplayName("桶不存在时创建并设置公开只读策略")
    void createBucket_whenNotExists_createsAndSetsPolicy() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(false);

        minioUtils.createBucket(BUCKET);

        verify(minioClient).makeBucket(any(MakeBucketArgs.class));
        verify(minioClient).setBucketPolicy(any(SetBucketPolicyArgs.class));
    }

    @Test
    @DisplayName("桶已存在时不重复创建")
    void createBucket_whenExists_doesNothing() throws Exception {
        when(minioClient.bucketExists(any(BucketExistsArgs.class))).thenReturn(true);

        minioUtils.createBucket(BUCKET);

        verify(minioClient, never()).makeBucket(any(MakeBucketArgs.class));
        verify(minioClient, never()).setBucketPolicy(any(SetBucketPolicyArgs.class));
    }

    @Test
    @DisplayName("公开访问 URL 拼接不会出现双斜杠")
    void getPublicUrl_trimsTrailingSlash() {
        ReflectionTestUtils.setField(minioUtils, "publicUrl", "http://127.0.0.1:9000/");

        String url = minioUtils.getPublicUrl(BUCKET, "avatar/a.png");

        assertEquals("http://127.0.0.1:9000/his-user-avatars/avatar/a.png", url);
    }

    @Test
    @DisplayName("从公开 URL 提取对象名")
    void extractObjectNameFromUrl_returnsObjectPath() {
        assertEquals("avatar/xxx.jpg",
                minioUtils.extractObjectNameFromUrl("http://minio:9000/avatars/avatar/xxx.jpg"));
        assertEquals("avatar/xxx.jpg",
                minioUtils.extractObjectNameFromUrl("http://minio:9000/avatars/avatar/xxx.jpg?X-Amz-Signature=abc"));
    }
}
