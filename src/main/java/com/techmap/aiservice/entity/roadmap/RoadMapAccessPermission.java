package com.techmap.aiservice.entity.roadmap;

import com.techmap.aiservice.enums.roadmap.ERoadMapPermission;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Builder
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class RoadMapAccessPermission {
  String userId;
  @Builder.Default
  ERoadMapPermission permission = ERoadMapPermission.VIEW;
}
