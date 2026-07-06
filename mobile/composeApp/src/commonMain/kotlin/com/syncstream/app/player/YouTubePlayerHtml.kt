package com.syncstream.app.player

/**
 * Resmî YouTube IFrame Player API'sini yükleyen paylaşılan HTML.
 * Kurallar:
 *  - İçerik indirilmez/parse edilmez; yalnızca resmî embed player çalışır.
 *  - Player her zaman görünürdür (display:none YOK) — WebView, UI'daki
 *    Mini Player alanını kaplar.
 * Android `AndroidBridge.postMessage`, iOS `webkit.messageHandlers.player`
 * üzerinden aynı satır protokolüyle native tarafa mesaj gönderilir.
 */
internal const val YOUTUBE_PLAYER_HTML = """<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<style>
  html, body { margin:0; padding:0; height:100%; background:#000; overflow:hidden; }
  #player { width:100%; height:100%; }
</style>
</head>
<body>
<div id="player"></div>
<script>
  function postToNative(msg) {
    if (window.AndroidBridge && window.AndroidBridge.postMessage) {
      window.AndroidBridge.postMessage(msg);
    } else if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.player) {
      window.webkit.messageHandlers.player.postMessage(msg);
    }
  }

  var tag = document.createElement('script');
  tag.src = 'https://www.youtube.com/iframe_api';
  document.head.appendChild(tag);

  var player;
  function onYouTubeIframeAPIReady() {
    player = new YT.Player('player', {
      width: '100%',
      height: '100%',
      playerVars: { playsinline: 1, controls: 1, rel: 0, enablejsapi: 1 },
      events: {
        onReady: function () {
          postToNative('ready');
          setInterval(function () {
            if (player && player.getCurrentTime) {
              postToNative('time:' + player.getCurrentTime());
            }
          }, 500);
        },
        onStateChange: function (e) {
          var t = (player && player.getCurrentTime) ? player.getCurrentTime() : 0;
          postToNative('state:' + e.data + ':' + t);
        }
      }
    });
  }

  function jsLoadVideo(id, start) { if (player) player.loadVideoById(id, start); }
  function jsPlay() { if (player) player.playVideo(); }
  function jsPause() { if (player) player.pauseVideo(); }
  function jsSeekTo(s) { if (player) player.seekTo(s, true); }
</script>
</body>
</html>
"""
