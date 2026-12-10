package com.trailrescue.api.auth;

import com.trailrescue.api.users.UserEntity;

public interface PasswordResetNotifier {

	void sendPasswordReset(UserEntity user, String rawToken);
}
