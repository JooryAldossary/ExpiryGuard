package com.expiryguard.app;

/** A local account stored in the users table. */
public class User {
    public long id;
    public String name;
    public String email;
    public String passwordHash;

    public User(long id, String name, String email, String passwordHash) {
        this.id = id;
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
    }
}
