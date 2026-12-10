package com.trailrescue.api.auth;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetTokenEntity, UUID> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select token from PasswordResetTokenEntity token join fetch token.user where token.tokenHash = :tokenHash")
	Optional<PasswordResetTokenEntity> findForUpdateByTokenHash(@Param("tokenHash") String tokenHash);
}
