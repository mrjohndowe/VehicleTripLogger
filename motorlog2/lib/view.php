<?php
declare(strict_types=1);

function render_app(string $mode,string $csrf,?array $actor=null,array $settings=[],array $error=[]): never {
    header('Content-Type: text/html; charset=utf-8');
    $boot=json_encode(['mode'=>$mode,'csrf'=>$csrf,'actor'=>$actor,'site'=>$settings['site_name'] ?? 'Motorlog','version'=>installed_version(),
        'demo'=>preview_mode(),'today'=>today_iso(),'time_zone'=>WORKSPACE_TIMEZONE,'currencies'=>CURRENCIES,'error'=>$error],JSON_HEX_TAG|JSON_HEX_AMP|JSON_HEX_APOS|JSON_HEX_QUOT|JSON_INVALID_UTF8_SUBSTITUTE|JSON_THROW_ON_ERROR);
    $title=$mode==='setup'?'Set up your workspace':($mode==='login'?'Sign in':'Fleet dashboard');
    ?><!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><meta name="theme-color" content="#f7f8fc">
<title><?=esc($title)?> · <?=esc($settings['site_name'] ?? 'Motorlog')?></title><meta name="description" content="Motorlog is your connected vehicle, trip, and maintenance workspace.">
<link rel="icon" href="assets/logo.svg" type="image/svg+xml"><link rel="stylesheet" href="assets/app.css"><script src="assets/theme.js"></script></head>
<body><div id="app" aria-busy="true"><div class="launch"><img src="assets/logo.svg" alt=""><div>Opening Motorlog<span>Getting your workspace ready…</span></div></div></div>
<template id="workspace-back-button"><button type="button" class="btn secondary sm" data-action="back">Back</button></template>
<noscript><p class="noscript">Motorlog requires JavaScript to edit and synchronize your workspace.</p></noscript>
<script type="application/json" id="boot"><?=$boot?></script><script src="assets/app.js" type="module"></script></body></html><?php
    exit;
}

function render_mobile_install(array $links): never {
    header('Content-Type: text/html; charset=utf-8');
    ?>
<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Install VehicleTripLogger</title><link rel="stylesheet" href="assets/app.css"><script src="assets/theme.js"></script></head>
<body><main class="content">
<section class="page-heading"><div><h1>Install VehicleTripLogger</h1><p>Open this page on the phone where you want to install the app.</p></div><a class="btn secondary" href="./">Back to Motorlog</a></section>
<div class="panel-grid">
 <section class="panel"><div class="panel-head"><div><h2>Android</h2><p>Open releases, download the VehicleTripLogger APK, then open it to install. GitHub may ask you to sign in.</p></div></div><div class="modal-body"><a class="btn primary" href="<?=esc($links['android'])?>">Download Android app</a></div></section>
 <section class="panel"><div class="panel-head"><div><h2>iPhone and iPad</h2><p><?=$links['ios']?'Open the Apple distribution page to install or update.':'An Apple installation link has not been configured for this workspace.'?></p></div></div><?php if ($links['ios']): ?><div class="modal-body"><a class="btn primary" href="<?=esc($links['ios'])?>"><?=$links['store_id']?'Open App Store':'Open TestFlight'?></a></div><?php endif; ?></section>
</div>
<p>After installation, sign in to Motorlog and generate a personal API token in Settings. Enter your workspace address and token in the app.</p>
</main></body></html>
    <?php exit;
}
