package com.paylnk.paylink.biller.integration.callback;

import com.paylnk.paylink.biller.integration.api.BillerCallback;

public record BillerCallbackReceivedEvent(BillerCallback callback) {}