package com.jamie.passvault;

import android.credentials.ClearCredentialStateException;
import android.credentials.CreateCredentialException;
import android.credentials.GetCredentialException;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.service.credentials.BeginCreateCredentialRequest;
import android.service.credentials.BeginCreateCredentialResponse;
import android.service.credentials.BeginGetCredentialRequest;
import android.service.credentials.BeginGetCredentialResponse;
import android.service.credentials.ClearCredentialStateRequest;
import android.service.credentials.CredentialProviderService;

/** Keyo 通行密钥提供方（Android 14+）：系统选择器里出现 Keyo，
 *  选中后由 PasskeyActionActivity 解锁并完成创建/签名。 */
public final class PasskeyCredentialProviderService
        extends CredentialProviderService {

    @Override
    public void onBeginCreateCredential(BeginCreateCredentialRequest request,
            CancellationSignal cancellationSignal,
            OutcomeReceiver<BeginCreateCredentialResponse,
                    CreateCredentialException> callback) {
        BeginCreateCredentialResponse.Builder response =
                new BeginCreateCredentialResponse.Builder();
        if (Passkey.isPublicKeyType(request.getType())) {
            response.addCreateEntry(
                    PasskeyProviderSupport.createEntry(this,
                            request.getCallingAppInfo()));
        }
        callback.onResult(response.build());
    }

    @Override
    public void onBeginGetCredential(BeginGetCredentialRequest request,
            CancellationSignal cancellationSignal,
            OutcomeReceiver<BeginGetCredentialResponse,
                    GetCredentialException> callback) {
        callback.onResult(PasskeyProviderSupport.beginGetResponse(this,
                request.getBeginGetCredentialOptions(),
                request.getCallingAppInfo()));
    }

    @Override
    public void onClearCredentialState(ClearCredentialStateRequest request,
            CancellationSignal cancellationSignal,
            OutcomeReceiver<Void, ClearCredentialStateException> callback) {
        callback.onResult(null);
    }
}
