<?php
declare(strict_types=1);

require_once __DIR__.'/lib/core.php';
require_once __DIR__.'/lib/fleet.php';
require_once __DIR__.'/lib/trip_routes.php';
require_once __DIR__.'/lib/documents.php';
require_once __DIR__.'/lib/services.php';
require_once __DIR__.'/lib/access.php';
require_once __DIR__.'/lib/printing.php';
require_once __DIR__.'/lib/view.php';
ini_set('display_errors','0');
header('X-Content-Type-Options: nosniff');
header('X-Frame-Options: SAMEORIGIN');
header('Referrer-Policy: same-origin');
header('Permissions-Policy: camera=(), geolocation=(self), microphone=()');
header("Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' blob: data:; font-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'self'; frame-ancestors 'self'; form-action 'self'");
header('Cache-Control: no-store, private');

function send_json(array $data, int $status=200): never {
    http_response_code($status); header('Content-Type: application/json; charset=utf-8');
    echo json_text($data); exit;
}
function payload(): array {
    $length=(int)($_SERVER['CONTENT_LENGTH'] ?? 0);
    if ($length>7_300_000) fail('This upload is too large.',413,'file_size');
    if (!str_starts_with(strtolower($_SERVER['CONTENT_TYPE'] ?? ''),'application/json')) fail('Send application/json.',415,'json_required');
    $raw=file_get_contents('php://input',false,null,0,7_300_001);
    if ($raw===false || strlen($raw)>7_300_000) fail('This upload is too large.',413,'file_size');
    try { $d=json_decode($raw,true,64,JSON_THROW_ON_ERROR); } catch (JsonException $e) { fail('Invalid JSON request.',400,'bad_json'); }
    if (!is_array($d) || !str_starts_with(ltrim($raw),'{')) fail('Send a JSON object.',400,'bad_json');
    return [$d,$raw];
}
function download_file(string $path,string $name,string $type): never {
    if (!is_file($path)) fail('This download is not available in this release.',404,'not_found');
    header('Content-Type: '.$type); header('Content-Disposition: attachment; filename="'.$name.'"');
    header('Content-Length: '.filesize($path)); readfile($path); exit;
}

$route=is_string($_GET['r'] ?? '') ? ($_GET['r'] ?? '') : '';
$method=$_SERVER['REQUEST_METHOD'] ?? 'GET';
try {
    if ($route==='ping' && in_array($method,['GET','HEAD'],true)) {
        $ok=installed();
        send_json(['ok'=>true,'app'=>'Motorlog','installed'=>$ok,'version'=>installed_version(), 'message'=>$ok ? 'Motorlog is online.' : 'Website onboarding is not complete. Open the website in a browser.']);
    }
    if ($route==='download' && $method==='GET') download_file(APP_ROOT.'/desktop/motorlog.py','motorlog.py','text/x-python; charset=utf-8');
    if ($route==='install-app' && $method==='GET') render_mobile_install(mobile_install_links());
    if ($route==='desktop-bundle' && $method==='GET') download_file(APP_ROOT.'/desktop/motorlog-desktop.zip','motorlog-desktop.zip','application/zip');
    if ($route==='install') {
        guarded(static function (): void { setup_open(); });
        if ($method==='GET' || $method==='HEAD') { start_session(); render_app('setup',$_SESSION['csrf']); }
        if ($method!=='POST') fail('Use GET or POST for setup.',405,'method');
        check_csrf(); [$d]=payload();
        $a=$d['action'] ?? 'install';
        if ($a==='test') send_json(['ok'=>true,...setup_test($d)]);
        if ($a!=='install') fail('Unknown setup action.',400);
        $result=setup_install($d); set_browser_user((int)$result['user_id']); unset($result['user_id']);
        send_json(['ok'=>true,...$result],201);
    }
    if ($route==='' && in_array($method,['GET','HEAD'],true)) {
        if (!installed()) {
            guarded(static function (): void { setup_open(); });
            start_session(); render_app('setup',$_SESSION['csrf']);
        }
        $db=checked_db(); $user=browser_user($db);
        render_app($user ? 'app' : 'login',$_SESSION['csrf'], $user,settings($db));
    }
    if ($route==='catalog' && $method==='GET' && !installed()) {
        guarded(static function (): void { setup_open(); });
        send_json(['ok'=>true,...catalog_endpoint($_GET)]);
    }
    $db=checked_db();
    if ($route==='login' && $method==='POST') { [$d]=payload(); send_json(['ok'=>true,...sign_in($db,$d)]); }
    if ($route==='mobile-login' && $method==='POST') {
        [$data]=payload();
        $user=authenticate_account($db,$data);
        require_mobile_assignment($db,(int)$user['id']);
        header('Cache-Control: no-store');
        send_json(['ok'=>true,...write_token($db,$user,'create',['label'=>'Vehicle Trip Logger mobile'])]);
    }
    if ($route==='logout' && $method==='POST') {
        check_csrf(); $_SESSION=['csrf'=>bin2hex(random_bytes(32)),'demo_signed_out'=>true]; session_regenerate_id(true);
        send_json(['ok'=>true]);
    }
    if ($method==='POST' && $route==='live') {
        $actor=request_actor($db,true); [$data]=payload();
        send_json(['ok'=>true,...save_live_vehicle($db,$actor,$data)]);
    }
    if ($method==='POST' && $route==='live-zones') {
        $actor=request_actor($db,true); [$data]=payload();
        send_json(['ok'=>true,'zone'=>create_live_zone($db,$actor,$data)]);
    }
    if ($method==='POST' && $route==='live-stop') {
        $actor=request_actor($db,true); [$data]=payload();
        $vehicle=id_field($data['vehicle_id'] ?? null,'Vehicle');
        $sample=integer_field($data['sampled_ms'] ?? null,'Location sample time',1,253402300799999);
        statement($db,'DELETE FROM vehicle_live WHERE vehicle_id=? AND user_id=? AND sampled_ms=?',[$vehicle,(int)$actor['id'],$sample]);
        send_json(['ok'=>true]);
    }
    if ($method==='POST' && $route==='save') {
        $actor=request_actor($db,true); [$d,$raw]=payload();
        $result=mutate($db,$actor,(string)($_SERVER['HTTP_IDEMPOTENCY_KEY'] ?? ''),$raw,static fn()=>save_resource($db,$actor,$d));
        send_json(['ok'=>true,...$result]);
    }
    if (!in_array($method,['GET','HEAD'],true)) fail('This method is not available.',405,'method');
    $actor=request_actor($db);
    switch ($route) {
        case 'accounts':
            require_admin($actor);
            send_json(['ok'=>true,'accounts'=>account_list($db)]);
        case 'live':
            $locations=live_vehicles($db);
            if (!is_admin($actor)) {
                $assigned=assigned_vehicles($db,(int)$actor['id']);
                $locations=array_values(array_filter($locations,static fn($row)=>in_array((int)$row['vehicle_id'],$assigned,true)));
            }
            send_json(['ok'=>true,'locations'=>$locations]);
        case 'live-zones':
            send_json(['ok'=>true,'can_create'=>is_admin($actor),
                'zones'=>rows($db,'SELECT id,name,latitude,longitude,radius_m,cooldown_minutes FROM live_zones ORDER BY name,id'),
                'entries'=>rows($db,'SELECT * FROM live_zone_entries ORDER BY id DESC LIMIT 30')]);
        case 'live-map':
            $vehicle=id_field($_GET['vehicle_id'] ?? null,'Vehicle');
            require_vehicle_access($db,$actor,$vehicle);
            $point=live_vehicles($db,$vehicle)[0] ?? null;
            $mobile=($_GET['format'] ?? null)==='json';
            header('Cache-Control: private, no-store');
            if ($mobile) ob_start();
            else header('Content-Type: text/html; charset=utf-8');
            header('Referrer-Policy: strict-origin-when-cross-origin');
            header("Content-Security-Policy: default-src 'none'; img-src https://tile.openstreetmap.org; style-src 'self' 'unsafe-inline'; font-src 'self'; frame-ancestors 'self'");
            echo '<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Vehicle location</title><link rel="stylesheet" href="assets/app.css"><body class="live-map-document">';
            if ($point) {
                $bearing=$point['bearing']===null ? null : fmod((float)$point['bearing'],360);
                $declination=$point['declination']===null ? null : (float)$point['declination'];
                $mode=$_GET['orientation'] ?? 'true';
                $manual=filter_var($_GET['rotation'] ?? 0,FILTER_VALIDATE_INT,['options'=>['min_range'=>0,'max_range'=>359]]);
                $rotation=match ($mode) {
                    'magnetic'=>-($declination ?? 0), 'heading'=>-($bearing ?? 0), 'manual'=>-(float)$manual, default=>0.0,
                };
                $label=match ($mode) {
                    'magnetic'=>$declination===null?'Magnetic north unavailable · True north up':'Magnetic north up',
                    'heading'=>$bearing===null?'Heading unavailable · True north up':'Heading up',
                    'manual'=>'Rotation '.(int)$manual.'°', default=>'True north up',
                };
                $km=settings($db)['unit']==='km';
                $speed=$point['speed']===null ? 'Speed unavailable' : number_format((float)$point['speed']*($km?3.6:2.236936),1).($km?' km/h':' mph');
                $compass=['N','NE','E','SE','S','SW','W','NW'];
                $direction=$bearing===null ? 'Course unavailable' : $compass[(int)round($bearing/45)%8].' · '.((int)round($bearing)%360).'° true';
                $name=vehicle_name(require_row($db,'vehicles',$vehicle,'Vehicle'));
                echo '<figure><div class="live-map-stage"><div class="live-orientation">'.esc($label).'</div>';
                echo '<div class="live-compass" aria-label="True north"><svg viewBox="0 0 36 36" aria-hidden="true"><path transform="rotate('.esc($rotation).' 18 18)" d="M18 5l-6 19 6-4 6 4Z" fill="#ff586c"/><text x="18" y="31" text-anchor="middle" fill="#fff" font-size="9">N</text></svg></div>';
                echo '<div class="live-vehicle-callout"><strong>'.esc($name).'</strong><div><b>'.esc($speed).'</b><span>'.esc($direction).'</span></div></div>';
                trip_route_map([['lat'=>$point['latitude'],'lon'=>$point['longitude']]],true,$rotation,$bearing,$point['travel_mode']);
                echo '</div><figcaption>'.trip_map_attribution().'</figcaption></figure>';
            }
            else echo '<p>No recent location.</p>';
            echo '</body></html>';
            if ($mobile) send_json(['ok'=>true,'html'=>ob_get_clean()]);
            exit;
        case 'state': send_json(['ok'=>true,...workspace_state($db,$actor)]);
        case 'catalog': send_json(['ok'=>true,...catalog_endpoint($_GET)]);
        case 'tokens':
            if (!empty($_SERVER['HTTP_AUTHORIZATION']) || !empty($_SERVER['REDIRECT_HTTP_AUTHORIZATION'])) fail('Manage desktop tokens in website Settings.',403,'forbidden');
            send_json(['ok'=>true,'tokens'=>token_list($db,$actor)]);
        case 'updates': send_json(['ok'=>true,...updates_check($db,($_GET['manual'] ?? '')==='1')]);
        case 'mobile-update':
            $platform=choice_field($_GET['platform'] ?? '',['android','ios'],'Mobile platform');
            $version=text_field($_GET['installed'] ?? '', 'Installed app version',100,true);
            send_json(['ok'=>true,...mobile_update($platform,$version)]);
        case 'document':
            $record=document_row($db,id_field($_GET['id'] ?? null,'Document'));
            if ($record['doc_type']!=='inspection') require_admin($actor);
            require_vehicle_access($db,$actor,$record['vehicle_id']);
            send_json(['ok'=>true,'document'=>document_pack($db,$record)]);
        case 'trip-view':
            $trip=require_row($db,'trips',id_field($_GET['id'] ?? null,'Trip'),'Trip');
            require_vehicle_access($db,$actor,$trip['vehicle_id']);
            print_trip_route($db,(int)$trip['id']);
        case 'trip-csv': export_csv($db,'trip',$_GET,$actor);
        case 'expense-csv': require_admin($actor); export_csv($db,'expense',$_GET,$actor);
        case 'image':
            $pic=photo_file($db,id_field($_GET['id'] ?? null,'Photo'));
            if ($pic['owner_kind']==='fuel') require_vehicle_access($db,$actor,fuel_receipt_expense($db,(int)$pic['owner_id'])['vehicle_id']);
            elseif ($pic['owner_kind']!=='inspection') require_admin($actor);
            else require_vehicle_access($db,$actor,document_row($db,(int)$pic['owner_id'],'inspection')['vehicle_id']);
            header('Content-Type: '.$pic['mime']); header('Content-Length: '.filesize($pic['path']));
            if ($pic['owner_kind']==='payment') {
                header('Cache-Control: private, no-store');
                $extension=match($pic['mime']) { 'application/pdf'=>'pdf', 'image/png'=>'png', default=>'jpg' };
                header('Content-Disposition: attachment; filename="payment-receipt-'.$pic['id'].'.'.$extension.'"');
            } else {
                header('Content-Disposition: inline; filename="motorlog-image.'.($pic['mime']==='image/png' ? 'png':'jpg').'"');
            }
            readfile($pic['path']); exit;
        case 'print': case 'pdf':
            $type=choice_field($_GET['type'] ?? '',['inspection','sale'],'document type');
            if ($type==='sale') require_admin($actor);
            $id=id_field($_GET['id'] ?? '', 'Document',false);
            $record=$id ? document_row($db,$id,$type) : null;
            if ($record) require_vehicle_access($db,$actor,$record['vehicle_id']);
            $d=$record ? document_pack($db,$record) : [];
            if ($route==='print') print_html($type,$d);
            print_pdf($db,$type,$d);
        default: fail('This page was not found.',404,'not_found');
    }
} catch (HttpFault $e) {
    if (in_array($method,['GET','HEAD'],true) && ($route==='' || $route==='install')) {
        http_response_code($e->status); render_app('blocked','',null,[],['message'=>$e->getMessage(),'code'=>$e->errorCode]);
    }
    send_json(['ok'=>false,'message'=>$e->getMessage(),'code'=>$e->errorCode],$e->status);
} catch (Throwable $e) {
    error_log('Motorlog: '.get_class($e).' stage='.$route.' at '.basename($e->getFile()).':'.$e->getLine().' code='.(string)$e->getCode());
    if ($route==='') { http_response_code(503); render_app('blocked','',null,[],['message'=>'The workspace could not be opened. Verify the private configuration and database service.','code'=>'server_error']); }
    send_json(['ok'=>false,'message'=>'The server could not complete this request. Your input has not been discarded. Check the connection and retry.','code'=>'server_error'],503);
}
