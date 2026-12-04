package com.kuajing.backend.nudge;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * 单用户设置表，本期仅干预开关；id 固定为 1。
 */
@Entity
@Table(name = "user_settings")
public class UserSettings {

    @Id
    private Long id;

    private Boolean nudgeEnabled;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Boolean getNudgeEnabled() {
        return nudgeEnabled;
    }

    public void setNudgeEnabled(Boolean nudgeEnabled) {
        this.nudgeEnabled = nudgeEnabled;
    }
}
