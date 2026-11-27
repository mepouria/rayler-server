package com.rayler.domain.gamification;

import com.rayler.common.base.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/** Admin-managed profanity / rudeness word list feeding the bad-sport detector. */
@Entity
@Table(name = "arena_moderation_words", uniqueConstraints = @UniqueConstraint(name = "uk_moderation_word", columnNames = "word"))
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ModerationWord extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** The word or phrase (stored normalised: lowercase, trimmed). */
    @Column(nullable = false, length = 80)
    private String word;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}
