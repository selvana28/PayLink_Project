package com.paylnk.paylink.biller.integration.factory;

import com.paylnk.paylink.biller.catalog.service.IntegrationAvailability;
import com.paylnk.paylink.biller.integration.api.BillerAdapter;
import com.paylnk.paylink.biller.integration.api.BillerNotSupportedException;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@Component
public class BillerAdapterFactory implements IntegrationAvailability {

    private final Map<String, BillerAdapter> adaptersByCode;

    public BillerAdapterFactory(List<BillerAdapter> adapters) {
        Map<String, BillerAdapter> index = new LinkedHashMap<>();
        for (BillerAdapter adapter : adapters) {
            String code = normalise(adapter.billerCode());
            if (index.putIfAbsent(code, adapter) != null) {
                throw new IllegalStateException("Two adapters are registered for biller " + code);
            }
        }
        this.adaptersByCode = Collections.unmodifiableMap(index);
    }

    public BillerAdapter forBiller(String billerCode) {
        BillerAdapter adapter = billerCode == null ? null : adaptersByCode.get(normalise(billerCode));
        if (adapter == null) {
            throw new BillerNotSupportedException(billerCode);
        }
        return adapter;
    }

    public boolean supports(String billerCode) {
        return billerCode != null && adaptersByCode.containsKey(normalise(billerCode));
    }

    @Override
    public boolean isIntegrated(String billerCode) {
        return supports(billerCode);
    }

    public Set<String> supportedBillerCodes() {
        return adaptersByCode.keySet();
    }

    private static String normalise(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}