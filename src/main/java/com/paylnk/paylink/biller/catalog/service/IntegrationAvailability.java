package com.paylnk.paylink.biller.catalog.service;

public interface IntegrationAvailability {

    boolean isIntegrated(String billerCode);
}