package com.snippets.manager.snippetsmanager.services;

import com.snippets.manager.snippetsmanager.models.AppUser;
import com.snippets.manager.snippetsmanager.repositories.AppUserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;

@Service
public class AppUserService {

    private final AppUserRepository appUserRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;

    public AppUserService(AppUserRepository appUserRepository, ApplicationEventPublisher eventPublisher,
                          TransactionTemplate transactionTemplate) {
        this.appUserRepository = appUserRepository;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * Returns the user the token belongs to, creating it on the first sign-in and keeping email and name current.
     */
    public AppUser resolve(Jwt token) {
        String googleSub = token.getSubject();
        String email = token.getClaimAsString("email");
        String name = token.getClaimAsString("name");

        AppUser user = appUserRepository.findByGoogleSub(googleSub).orElseGet(() -> create(googleSub));
        if (!Objects.equals(user.getEmail(), email) || !Objects.equals(user.getName(), name)) {
            user.setEmail(email);
            user.setName(name);
            user = appUserRepository.save(user);
        }
        return user;
    }

    private AppUser create(String googleSub) {
        AppUser user = new AppUser();
        user.setGoogleSub(googleSub);
        try {
            // one transaction, so parallel requests never see the user without the data created by event listeners;
            // it ends before the catch block, because PostgreSQL rejects queries in a failed transaction
            return transactionTemplate.execute(status -> {
                AppUser created = appUserRepository.save(user);
                eventPublisher.publishEvent(new UserCreatedEvent(created));
                return created;
            });
        } catch (DataIntegrityViolationException e) {
            // parallel first requests of the same user: another request has just created it
            return appUserRepository.findByGoogleSub(googleSub).orElseThrow(() -> e);
        }
    }
}
