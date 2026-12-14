package com.aeromes.extensions.exceptions;

/** A later failure cannot establish the absence of an earlier production write. */
final class ResultPolicy {
    private ResultPolicy(){}
    record Decision(String status,boolean uncertain){}
    static Decision failure(String previousStatus,boolean previousUncertain,boolean outbound,int code,boolean transportUncertain){
        if(previousUncertain||"UNKNOWN".equals(previousStatus))return new Decision("UNKNOWN",true);
        if("ACCEPTED".equals(previousStatus))return new Decision("ACCEPTED",false);
        if(outbound&&transportUncertain)return new Decision("UNKNOWN",true);
        return new Decision(code==1002?"REGISTERED":outbound?"REJECTED":"REVIEW",false);
    }
}
