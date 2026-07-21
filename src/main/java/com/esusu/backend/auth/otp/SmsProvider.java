package com.esusu.backend.auth.otp;


public interface SmsProvider {

    void send(String phone, String message);
    String name();
}
