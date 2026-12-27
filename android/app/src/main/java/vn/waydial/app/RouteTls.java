package vn.waydial.app;

import java.security.cert.*;
import javax.net.ssl.*;

/** Never return raw provider messages (they can contain the request URL). */
final class RouteTls {
    static String explain(Throwable error) {
        boolean tls=false, cert=false, handshake=false;
        for (int depth=0; depth<10 && error!=null; depth++,error=error.getCause()) {
            if (error instanceof CertificateExpiredException) return "TLS · Chứng chỉ hết hạn";
            if (error instanceof CertificateNotYetValidException) return "TLS · Chứng chỉ chưa có hiệu lực";
            if (error instanceof SSLPeerUnverifiedException) return "TLS · Không xác minh được danh tính máy chủ";
            if (error instanceof CertPathValidatorException) {
                CertPathValidatorException.Reason r=((CertPathValidatorException)error).getReason();
                if (r==CertPathValidatorException.BasicReason.EXPIRED) return "TLS · Chứng chỉ hết hạn";
                if (r==CertPathValidatorException.BasicReason.NOT_YET_VALID) return "TLS · Chứng chỉ chưa có hiệu lực";
                if (r==CertPathValidatorException.BasicReason.REVOKED) return "TLS · Chứng chỉ bị thu hồi";
            }
            cert |= error instanceof CertificateException || error instanceof CertPathValidatorException;
            handshake |= error instanceof SSLHandshakeException;
            tls |= error instanceof SSLException;
        }
        if (cert) return "TLS · Không xác thực được chuỗi chứng chỉ";
        if (handshake) return "TLS · Không thiết lập được phiên bảo mật";
        return tls ? "TLS · Kết nối bảo mật bị gián đoạn" : null;
    }
}
