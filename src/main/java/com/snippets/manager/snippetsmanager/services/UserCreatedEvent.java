package com.snippets.manager.snippetsmanager.services;

import com.snippets.manager.snippetsmanager.models.AppUser;

/**
 * Published on a user's first sign-in, inside the transaction that creates the user.
 */
public record UserCreatedEvent(AppUser user) {
}
