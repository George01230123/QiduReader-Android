package io.qidu;

import java.io.InterruptedIOException;
import java.net.*;
import java.security.cert.CertificateException;
import java.util.*;
import javax.net.ssl.SSLHandshakeException;
import org.junit.Test;
import static org.junit.Assert.*;

/** Local failure fixtures, including the reserved address visible in the user's VPN recording. */
public class RepositoryDiagnosisTest {
    @Test public void certificateValidityAndHostnameHaveDifferentSuggestions(){
        assertTrue(Repository.explain(new java.security.cert.CertificateExpiredException()).contains("过期"));
        assertTrue(Repository.explain(new java.security.cert.CertificateNotYetValidException()).contains("尚未生效"));
        assertTrue(Repository.explain(new javax.net.ssl.SSLPeerUnverifiedException("Hostname example.org not verified")).contains("域名不匹配"));
    }
    @Test public void certPathFailureWinsOverWrappedResetAndIsNeverRetryable(){
        SSLHandshakeException failure=new SSLHandshakeException("Connection reset");
        failure.initCause(new java.security.cert.CertPathValidatorException("Trust anchor not found"));
        assertTrue(Repository.explain(failure).contains("证书链"));
        assertFalse(NetworkTransport.retryable(failure));
    }
    @Test public void tlsTimeoutAndEofAreNotHttpTimeoutOrUnknownFailure(){
        Repository trace=new Repository();trace.secureConnectStart(null);
        assertTrue(trace.explainFailure(new SocketTimeoutException("read timed out")).contains("TLS 握手超时"));
        assertTrue(trace.explainFailure(new java.io.EOFException()).contains("提前关闭"));
    }
    @Test public void explicitProtocolAlertDoesNotBecomeAReset(){
        String message=Repository.explain(new SSLHandshakeException("Received fatal alert: protocol_version"));
        assertTrue(message,message.contains("TLS 版本"));assertFalse(message.contains("Connection reset"));
    }
    Repository.Blocked blocked(String... addresses)throws Exception{
        List<InetAddress> answers=new ArrayList<>();
        for(String address:addresses)answers.add(InetAddress.getByName(address));
        return assertThrows(Repository.Blocked.class,()->Repository.filter(answers,new StringBuilder()));
    }
    @Test public void actualFakeIpIsReportedInsteadOfAnUnrelatedExample()throws Exception{
        String message=Repository.explain(blocked("198.18.0.97"));
        assertTrue(message,message.contains("198.18.0.97"));
        assertFalse(message,message.contains("198.18.0.10"));
        assertTrue(message,message.contains("Fake-IP"));
        assertTrue(message,message.contains("私人 DNS"));
        assertTrue(message,message.contains("路由器"));
    }
    @Test public void fakeIpClassificationCoversTheEntireBenchmarkRange()throws Exception{
        assertTrue(Repository.explain(blocked("198.19.255.254")).contains("Fake-IP"));
        String local=Repository.explain(blocked("192.168.1.1"));
        assertTrue(local,local.contains("192.168.1.1"));
        assertFalse(local,local.contains("Fake-IP"));
    }
    @Test public void blockedAddressSummaryIsBoundedButAllAnswersAreChecked()throws Exception{
        String[] addresses=new String[24];
        for(int i=0;i<addresses.length;i++)addresses[i]="10.0.0."+(i+1);
        addresses[23]="198.18.0.97";
        String message=Repository.explain(blocked(addresses));
        assertTrue(message,message.contains("10.0.0.1"));
        assertTrue(message,message.contains("Fake-IP"));
        assertTrue(message,message.length()<1000);
        assertFalse(message,message.contains("10.0.0.23"));
    }
    @Test public void tlsWrappedResetRemainsAHandshakeStageReset()throws Exception{
        SSLHandshakeException reset=new SSLHandshakeException("peer closed");
        reset.initCause(new SocketException("Connection reset"));
        String message=Repository.explain(reset);
        assertTrue(message,message.contains("TLS 握手"));
        assertTrue(message,message.contains("Connection reset"));
    }
    @Test public void certificateFailureIsNeverDescribedAsATransientReset(){
        SSLHandshakeException failure=new SSLHandshakeException("Connection reset");
        failure.initCause(new CertificateException("untrusted"));
        String message=Repository.explain(failure);
        assertTrue(message,message.contains("证书验证失败"));
        assertFalse(message,message.contains("Connection reset"));
    }
    @Test public void explicitCancellationDoesNotBecomeATimeout(){
        assertTrue(Repository.explain(new InterruptedIOException("已取消")).contains("已取消"));
        assertTrue(Repository.explain(new SocketTimeoutException("read timeout")).contains("超时"));
    }
    @Test public void handshakeStartRecordsThatTcpWasEstablished(){
        Repository trace=new Repository();trace.secureConnectStart(null);
        assertTrue(trace.diagnosticTrace(),trace.diagnosticTrace().contains("TCP 连接成功"));
        assertEquals("TLS 握手",trace.failureStage());
    }
    @Test public void foregroundExplanationUsesItsAttachedStageDiagnostic(){
        Repository trace=new Repository();trace.secureConnectStart(null);
        SocketException error=new SocketException("Connection reset");
        error.addSuppressed(new Repository.Failure(trace.explainFailure(error),trace.diagnosticTrace(),null));
        String message=Repository.explain(error);
        assertTrue(message,message.contains("TLS 握手阶段"));
        assertFalse(message,message.startsWith("TCP 连接收到"));
    }
    @Test public void attachedDiagnosticCannotOverrideCertificateFailure(){
        SSLHandshakeException error=new SSLHandshakeException("peer closed");
        error.initCause(new CertificateException("untrusted"));
        error.addSuppressed(new Repository.Failure("TLS 握手阶段连接被重置（Connection reset）","",null));
        assertTrue(Repository.explain(error).contains("证书验证失败"));
    }
}
