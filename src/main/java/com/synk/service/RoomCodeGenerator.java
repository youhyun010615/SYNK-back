package com.synk.service;

import java.security.SecureRandom;
import java.util.function.Predicate;

/**
 * 방 초대 코드 생성기.
 * - 길이 5, 대문자·숫자 (헷갈리는 0 O 1 I L 제외 31자) → 약 2,860만 가지
 * - FE 가입 입력창(5자, 대문자)과 그대로 호환되고, 이미 발급된 코드도 계속 유효하다.
 */
final class RoomCodeGenerator {

    static final int LENGTH = 5;
    static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int MAX_ATTEMPTS = 20;
    private static final SecureRandom RANDOM = new SecureRandom();

    private RoomCodeGenerator() {}

    static String next() {
        StringBuilder sb = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            sb.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    /** 이미 쓰는 코드(exists)와 겹치지 않는 코드를 만든다. */
    static String generateUnique(Predicate<String> exists) {
        for (int i = 0; i < MAX_ATTEMPTS; i++) {
            String code = next();
            if (!exists.test(code)) {
                return code;
            }
        }
        throw new IllegalStateException("방 초대 코드를 만들지 못했습니다. (중복이 계속됨)");
    }
}
