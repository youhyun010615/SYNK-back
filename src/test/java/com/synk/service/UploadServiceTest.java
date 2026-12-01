package com.synk.service;

import com.synk.global.exception.CustomException;
import com.synk.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 업로드 주소 발급 시 허용한 확장자만 통과하고, 저장 경로(key)가 예측 가능한 모양인지 검증한다. (네트워크 호출 없음) */
class UploadServiceTest {

    private UploadService service;

    @BeforeEach
    void setUp() {
        S3Presigner presigner = S3Presigner.builder()
                .region(Region.AP_NORTHEAST_2)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test")))
                .build();
        service = new UploadService(presigner);
        ReflectionTestUtils.setField(service, "bucket", "test-bucket");
        ReflectionTestUtils.setField(service, "region", "ap-northeast-2");
    }

    private static void assertRejected(Runnable call) {
        CustomException e = assertThrows(CustomException.class, call::run);
        assertEquals(ErrorCode.INVALID_REQUEST, e.getErrorCode());
    }

    @Test
    void 허용한_확장자는_종류별_폴더에_발급된다() {
        Map<String, String> video = service.generatePresignedUrl("mission_1_123.mp4", "video");
        Map<String, String> profile = service.generatePresignedUrl("me.JPG", "profile");

        assertTrue(video.get("fileUrl").matches("https://test-bucket\\.s3\\.ap-northeast-2\\.amazonaws\\.com/videos/[0-9a-f-]{36}\\.mp4"));
        assertTrue(profile.get("fileUrl").matches(".*/profiles/[0-9a-f-]{36}\\.jpg"));
    }

    @Test
    void 확장자가_없으면_mp4로_처리한다() {
        Map<String, String> result = service.generatePresignedUrl("recording", "video");

        assertTrue(result.get("fileUrl").endsWith(".mp4"));
    }

    @Test
    void 허용하지_않은_확장자는_거절한다() {
        assertRejected(() -> service.generatePresignedUrl("a.html", "video"));
        assertRejected(() -> service.generatePresignedUrl("a.exe", "profile"));
    }

    @Test
    void 확장자_자리에_경로_문자가_섞인_이름은_거절한다() {
        assertRejected(() -> service.generatePresignedUrl("a.b/../x", "video"));
    }
}
