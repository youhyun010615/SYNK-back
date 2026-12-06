package com.synk.service;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** 방 초대 코드가 FE 입력 규칙(5자, 대문자·숫자)에 맞고, 겹치면 다시 만드는지 검증한다. */
class RoomCodeGeneratorTest {

    @Test
    void 코드는_5자이고_허용한_글자만_쓴다() {
        for (int i = 0; i < 2000; i++) {
            String code = RoomCodeGenerator.next();
            assertEquals(5, code.length());
            assertTrue(code.matches("[2-9A-HJKMNP-Z]{5}"), code);
        }
    }

    @Test
    void 헷갈리는_글자는_쓰지_않는다() {
        for (char c : "01OIL".toCharArray()) {
            assertEquals(-1, RoomCodeGenerator.ALPHABET.indexOf(c), "포함되면 안 됨: " + c);
        }
        assertEquals(31, RoomCodeGenerator.ALPHABET.length());
    }

    @Test
    void 코드가_매번_다르게_만들어진다() {
        Set<String> codes = new HashSet<>();
        for (int i = 0; i < 1000; i++) {
            codes.add(RoomCodeGenerator.next());
        }
        assertTrue(codes.size() > 990, "겹침이 너무 많음: " + codes.size());
    }

    @Test
    void 이미_있는_코드면_다시_만든다() {
        AtomicInteger calls = new AtomicInteger();
        String code = RoomCodeGenerator.generateUnique(c -> calls.incrementAndGet() <= 3);

        assertEquals(4, calls.get());
        assertEquals(5, code.length());
    }

    @Test
    void 계속_겹치면_무한히_돌지_않고_실패한다() {
        assertThrows(IllegalStateException.class, () -> RoomCodeGenerator.generateUnique(c -> true));
    }
}
