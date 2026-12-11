// 방 생성시 필요한 정보를 담는다.

package com.synk.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;

import tools.jackson.databind.annotation.JsonDeserialize;
import com.synk.global.json.EndOfDayTimeDeserializer;

import java.time.LocalTime;

@Getter
public class CreateRoomRequest {

    @NotBlank
    @Size(max = 30, message = "방 이름은 30자 이하여야 합니다.")
    private String name;

    @Pattern(regexp = "https://.+", message = "썸네일 주소가 올바르지 않습니다.")
    @Size(max = 1000, message = "썸네일 주소가 올바르지 않습니다.")
    private String thumbnail;

    @Min(value = 1, message = "최대 인원은 1명 이상이어야 합니다.")
    @Max(value = 10, message = "최대 인원은 10명 이하여야 합니다.")
    private int maxMembers;

    @Min(value = 1, message = "일일 미션 수는 1개 이상이어야 합니다.")
    @Max(value = 10, message = "일일 미션 수는 10개 이하여야 합니다.")
    private int dailyMissionCount;

    @NotNull
    private LocalTime missionStartTime;

    // 프론트가 하루의 끝을 "24:00" 으로 보내므로 허용 (23:59:59 로 해석)
    @NotNull
    @JsonDeserialize(using = EndOfDayTimeDeserializer.class)
    private LocalTime missionEndTime;
}

