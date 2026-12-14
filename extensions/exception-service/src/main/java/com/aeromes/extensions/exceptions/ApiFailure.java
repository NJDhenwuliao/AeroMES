package com.aeromes.extensions.exceptions;
public class ApiFailure extends RuntimeException {
    final int status; final String code;
    public ApiFailure(int status,String code,String message){super(message);this.status=status;this.code=code;}
    static void require(boolean ok,int status,String code,String message){if(!ok)throw new ApiFailure(status,code,message);}
}
