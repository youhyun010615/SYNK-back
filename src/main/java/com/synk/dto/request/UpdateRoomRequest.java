// 방장이 방 설정을 수정할 때 사용

package com.synk.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Getter;

import tools.jackson.databind.annotation.JsonDeserialize;
import com.synk.global.json.EndOfDayTimeDeserializer;

import java.time.LocalTime;

@Getter
public class UpdateRoomRequest {

    // 모든 항목은 선택(null 이면 바꾸지 않음). 보낸 값은 아래 범위 안이어야 한다.
    @Pattern(regexp = "(?s).*\\S.*", message = "방 이름을 입력해주세요.")
    @Size(max = 30, message = "방 이름은 30자 이하여야 합니다.")
    private String name;
    @Pattern(regexp = "https://.+", message = "썸네일 주소가 올바르지 않습니다.")
    @Size(max = 1000, message = "썸네일 주소가 올바르지 않습니다.")
    private String thumbnail;
    @Min(value = 1, message = "최대 인원은 1명 이상이어야 합니다.")
    @Max(value = 10, message = "최대 인원은 10명 이하여야 합니다.")
    private Integer maxMembers;
    @Min(value = 1, message = "일일 미션 수는 1개 이상이어야 합니다.")
    @Max(value = 10, message = "일일 미션 수는 10개 이하여야 합니다.")
    private Integer dailyMissionCount;
    private LocalTime missionStartTime;
    // 프론트가 하루의 끝을 "24:00" 으로 보내므로 허용 (23:59:59 로 해석)
    @JsonDeserialize(using = EndOfDayTimeDeserializer.class)
    private LocalTime missionEndTime;
}

