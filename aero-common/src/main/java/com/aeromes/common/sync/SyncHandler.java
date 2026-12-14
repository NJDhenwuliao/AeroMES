package com.aeromes.common.sync;
public interface SyncHandler {
    boolean supports(String type);
    void handle(String type,String payload) throws Exception;
}
