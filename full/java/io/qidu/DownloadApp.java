package io.qidu;

import android.app.Application;
import android.net.*;

/** Shared by Full activities. SQLite remains the source of truth across process death. */
public final class DownloadApp extends Application {
    Library library;
    DownloadQueue queue;
    private ConnectivityManager connectivity;
    private final ConnectivityManager.NetworkCallback networks=new ConnectivityManager.NetworkCallback(){
        @Override public void onAvailable(Network network){queue.network(true);}
        @Override public void onLost(Network network){queue.network(connectivity.getActiveNetwork()!=null);}
    };
    synchronized void initialize(){
        if(queue!=null)return;
        library=new Library(this);
        queue=new DownloadQueue(library,()->{});
        connectivity=getSystemService(ConnectivityManager.class);
        try{
            if(connectivity!=null){
                connectivity.registerDefaultNetworkCallback(networks);
                queue.network(connectivity.getActiveNetwork()!=null);
            }
        }catch(SecurityException ignored){ /* transport failures still use queue retries */ }
        queue.start();
    }
    @Override public void onTerminate(){
        if(connectivity!=null)try{connectivity.unregisterNetworkCallback(networks);}catch(RuntimeException ignored){}
        if(queue!=null)queue.close(library::close);
        super.onTerminate();
    }
}
