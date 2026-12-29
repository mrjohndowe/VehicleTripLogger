<?php
declare(strict_types=1);

require_once __DIR__.'/access.php';

function catalog_snapshot(): array {
    static $data;
    if (isset($data)) return $data;
    $path=APP_ROOT.'/catalog/vpic.json';
    if (!is_file($path)) fail('The local catalog file is missing. Restore it from the release or run the refresh command; manual vehicle entry is still available.',503,'catalog_missing');
    $data=json_array(file_get_contents($path) ?: '');
    if (!isset($data['counts'],$data['makes'])) fail('The local catalog is unreadable. You can still enter a custom make and model.',503,'catalog_missing');
    return $data;
}
function catalog_endpoint(array $q): array {
    $data=catalog_snapshot();
    $type=choice_field($q['type'] ?? 'car',['car','motorcycle'],'vehicle type');
    $make=id_field($q['make'] ?? '', 'Make',false);
    $meta=array_intersect_key($data,array_flip(['source','source_url','retrieved','types','counts']));
    if ($make) {
        foreach ($data['makes'] as $r) if ((int)$r['id']===$make && array_key_exists($type,$r['types'])) {
            return ['models'=>array_map(static fn($m)=>['id'=>$m[0],'name'=>$m[1],'type'=>$type],$r['types'][$type]),'make'=>['id'=>$make,'name'=>$r['name'],'type'=>$type],'meta'=>$meta];
        }
        return ['models'=>[],'meta'=>$meta];
    }
    $out=[];
    foreach ($data['makes'] as $r) if (array_key_exists($type,$r['types'])) $out[]=['id'=>$r['id'],'name'=>$r['name'],'type'=>$type,'model_count'=>count($r['types'][$type])];
    return ['makes'=>$out,'meta'=>$meta];
}
function release_version(mixed $tag): ?string {
    if (!is_string($tag) || strlen($tag)>100 || !preg_match('/^v?((?:0|[1-9]\d{0,8})\.(?:0|[1-9]\d{0,8})\.(?:0|[1-9]\d{0,8}))(?:\+[0-9A-Za-z-]+(?:\.[0-9A-Za-z-]+)*)?$/D',$tag,$p)) return null;
    return $p[1];
}
function clean_repo(mixed $v): string {
    $r=text_field($v,'GitHub owner/repository',142);
    if ($r!=='' && (!preg_match('/^[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})\/[A-Za-z0-9_][A-Za-z0-9._-]{0,99}$/D',$r) || str_contains($r,'..') || str_ends_with($r,'.git'))) fail('Enter a GitHub repository as owner/repository.');
    return $r;
}
function release_candidate(array $r, string $repo): ?array {
    $tag=$r['tag_name'] ?? null;
    if (($r['draft'] ?? true)!==false || ($r['prerelease'] ?? true)!==false || empty($r['published_at']) ||
        !is_string($tag) || !str_starts_with($tag,'motorlog-v') || !($version=release_version(substr($tag,9))) || $tag!=='motorlog-v'.$version) return null;
    $prefix='https://github.com/'.$repo.'/releases/';
    $name='Motorlog2-XAMPP-v'.$version.'.zip';
    $download=$prefix.'download/'.$tag.'/'.$name;
    foreach (($r['assets'] ?? []) as $asset) {
        if (($asset['name'] ?? null)===$name && isset($asset['browser_download_url']) &&
            is_string($asset['browser_download_url']) && strcasecmp($asset['browser_download_url'],$download)===0) {
            return ['version'=>$version,'tag'=>$tag,'download'=>$download,'download_label'=>'Application ZIP',
                'notes'=>$prefix.'tag/'.$tag,'published_at'=>$r['published_at']];
        }
    }
    return null;
}
function github_read(string $repo, string $route): array {
    $headers=['Accept: application/vnd.github+json','X-GitHub-Api-Version: 2022-11-28'];
    $token=getenv('MOTORLOG_GITHUB_TOKEN');
    if (is_string($token) && preg_match('/^[A-Za-z0-9_]+$/D',$token)) $headers[]='Authorization: Bearer '.$token;
    return release_http('https://api.github.com/repos/'.$repo.$route,$headers);
}
function release_http(string $url, array $headers): array {
    if (!function_exists('curl_init')) {
        $headers[]='User-Agent: Motorlog-Release-Checker';
        $context=stream_context_create(['http'=>['header'=>implode("\r\n",$headers),'timeout'=>4,'ignore_errors'=>true,'follow_location'=>0],
            'ssl'=>['verify_peer'=>true,'verify_peer_name'=>true]]);
        $body=@file_get_contents($url,false,$context,0,2_000_001);
        $responseHeaders=function_exists('http_get_last_response_headers') ? http_get_last_response_headers() : ($http_response_header ?? []);
        if (!is_string($body) || strlen($body)>2_000_000 || !preg_match('/^HTTP\/\S+ (\d+)/',$responseHeaders[0] ?? '',$status)) return [0,[]];
        return [(int)$status[1],json_array($body)];
    }
    $raw='';
    $curl=curl_init($url);
    $options=[CURLOPT_USERAGENT=>'Motorlog-Release-Checker',CURLOPT_HTTPHEADER=>$headers,CURLOPT_TIMEOUT=>4,
        CURLOPT_FOLLOWLOCATION=>false,CURLOPT_SSL_VERIFYPEER=>true,CURLOPT_SSL_VERIFYHOST=>2,
        CURLOPT_WRITEFUNCTION=>static function ($handle,string $chunk) use (&$raw): int {
            if (strlen($raw)+strlen($chunk)>2_000_000) return 0;
            $raw.=$chunk;
            return strlen($chunk);
        }];
    if (PHP_OS_FAMILY==='Windows' && defined('CURLSSLOPT_NATIVE_CA')) $options[CURLOPT_SSL_OPTIONS]=CURLSSLOPT_NATIVE_CA;
    curl_setopt_array($curl,$options);
    if (curl_exec($curl)===false) return [0,[]];
    return [(int)curl_getinfo($curl,CURLINFO_RESPONSE_CODE),json_array($raw)];
}

function mobile_install_links(): array {
    $id=getenv('MOTORLOG_IOS_APP_STORE_ID');
    $testflight=getenv('MOTORLOG_IOS_TESTFLIGHT_URL');
    $store=is_string($id) && preg_match('/^[1-9][0-9]{0,14}$/D',$id) ? $id : null;
    return [
        'android'=>'https://github.com/mrjohndowe/VehicleTripLogger/releases',
        'ios'=>$store ? 'https://apps.apple.com/app/id'.$store :
            (is_string($testflight) && preg_match('~^https://testflight\.apple\.com/join/[A-Za-z0-9]+$~D',$testflight) ? $testflight : null),
        'store_id'=>$store,
    ];
}

function android_release(array $release): ?array {
    $tag=$release['tag_name'] ?? '';
    if (!is_string($tag) || !preg_match('/^v([0-9]+\.[0-9]+\.[0-9]+)$/D',$tag,$match) || !release_version($match[1]) ||
        ($release['draft'] ?? true)!==false || ($release['prerelease'] ?? true)!==false || empty($release['published_at'])) return null;
    $name='VehicleTripLogger-'.$tag.'.apk';
    $url='https://github.com/mrjohndowe/VehicleTripLogger/releases/download/'.$tag.'/'.$name;
    foreach (($release['assets'] ?? []) as $asset) {
        if (($asset['name'] ?? '')===$name && strcasecmp((string)($asset['browser_download_url'] ?? ''),$url)===0) return ['version'=>$match[1],'url'=>$url];
    }
    return null;
}

function mobile_update(string $platform, string $installed): array {
    if (!release_version($installed)) fail('Invalid installed mobile version.');
    $links=mobile_install_links();
    $base=['available'=>false,'version'=>null,'url'=>$links[$platform]];
    if ($platform==='ios' && !$links['store_id']) {
        return [...$base,'message'=>$links['ios']?'Open TestFlight to check for updates.':'An iOS distribution link has not been configured.'];
    }
    $cache=private_file('mobile-update-'.$platform.'.json');
    $saved=is_file($cache) ? json_array(file_get_contents($cache) ?: '') : [];
    $config=$platform==='ios' ? $links['store_id'] : ((bool)getenv('MOTORLOG_GITHUB_TOKEN')?'authenticated':'public');
    if (($saved['config'] ?? null)!==$config || time()-(int)($saved['checked'] ?? 0)>=900) {
        $latest=null;
        if ($platform==='ios') {
            [$status,$body]=release_http('https://itunes.apple.com/lookup?id='.$links['store_id'].'&country=us',['Accept: application/json']);
            $version=$body['results'][0]['version'] ?? null;
            if (release_version($version)) $latest=['version'=>$version,'url'=>$links['ios']];
        } else {
            [$status,$body]=github_read('mrjohndowe/VehicleTripLogger','/releases?per_page=30');
            if ($status===200) foreach ($body as $release) {
                if (!is_array($release)) continue;
                $candidate=android_release($release);
                if ($candidate && (!$latest || version_compare($candidate['version'],$latest['version'],'>'))) $latest=$candidate;
            }
        }
        $saved=['config'=>$config,'checked'=>time(),'latest'=>$latest,'status'=>$status];
        atomic_private($cache,json_text($saved));
    }
    $latest=$saved['latest'] ?? null;
    if (!$latest) return [...$base,'message'=>(($saved['status'] ?? 0)===200?'No published installer was found.':'The release service could not be checked. Use the install link to check manually.')];
    $available=version_compare($latest['version'],release_version($installed),'>');
    return [...$base,...$latest,'available'=>$available,'message'=>$available?'A newer version is available.':'You’re on the latest available version.'];
}
function latest_motorlog_release(string $repo): array {
    [$status,$refs]=github_read($repo,'/git/matching-refs/tags/motorlog-v');
    if ($status!==200) return [$status,null];
    $tags=[];
    foreach ($refs as $ref) {
        $name=$ref['ref'] ?? '';
        if (is_string($name) && preg_match('~^refs/tags/(motorlog-v([0-9]+\.[0-9]+\.[0-9]+))$~D',$name,$m) && release_version($m[2])) {
            $tags[$m[1]]=$m[2];
        }
    }
    uasort($tags,static fn($a,$b)=>version_compare($b,$a));
    foreach (array_keys($tags) as $tag) {
        [$status,$release]=github_read($repo,'/releases/tags/'.$tag);
        if ($status===404) continue;
        if ($status!==200) return [$status,null];
        $candidate=release_candidate($release,$repo);
        if ($candidate) return [200,$candidate];
    }
    return [200,null];
}
function updates_check(PDO $db, bool $manual): array {
    $repo=settings($db)['github_repo']; $installed=installed_version();
    $base=['installed'=>$installed,'repo'=>$repo,'latest'=>null,'available'=>false];
    if ($repo==='') return [...$base,'state'=>'unconfigured','message'=>'Set a GitHub owner/repository in Settings to enable update checks.'];
    clean_repo($repo);
    $cache=private_file('motorlog-release-'.hash('sha256',strtolower($repo)).'.json');
    $guard=fopen(private_file('releases.guard'),'c+b');
    if ($guard) { @chmod(private_file('releases.guard'),0600); flock($guard,LOCK_EX); }
    try {
        $saved=is_file($cache) ? json_array(file_get_contents($cache) ?: '') : [];
        $age=time()-(int)($saved['checked'] ?? 0);
        $ttl=$manual ? 60 : (($saved['state'] ?? '')==='offline' ? 300 : 3600);
        $hasToken=(bool)getenv('MOTORLOG_GITHUB_TOKEN');
        if (!$saved || $age >= $ttl || ($saved['authenticated'] ?? null)!==$hasToken || ($manual && in_array($saved['state'] ?? '',['offline','access_denied'],true))) {
            [$status,$latest]=latest_motorlog_release($repo);
            $state=$latest ? 'release' : match ($status) {
                200=>'not_found',
                401,404=>'access_denied',
                default=>'offline',
            };
            $saved=['checked'=>time(),'state'=>$state,'latest'=>$latest,'authenticated'=>$hasToken];
            atomic_private($cache,json_text($saved));
        }
    } finally { if ($guard) { flock($guard,LOCK_UN); fclose($guard); } }
    $latest=$saved['latest'] ?? null; $available=$latest && release_version($installed) && version_compare($latest['version'],release_version($installed),'>');
    $message=match ($saved['state']) {
      'release'=>$available ? 'A newer stable release is available.' : 'You’re on the latest available stable release.',
      'not_found'=>'GitHub is reachable, but no published Motorlog2 release with a website ZIP was found.',
      'access_denied'=>$hasToken ? 'GitHub denied access. Check the repository name and the server token’s read access.' : 'GitHub denied access. For a private repository, set MOTORLOG_GITHUB_TOKEN on the server.',
      default=>'GitHub could not be reached. Your workspace is unaffected; try again later.',
    };
    return [...$base,'latest'=>$latest,'available'=>(bool)$available,'state'=>$saved['state'],'message'=>$message];
}
function token_list(PDO $db, array $actor): array {
    return rows($db,'SELECT id,label,created_at,expires_at,revoked_at FROM api_tokens WHERE user_id=? ORDER BY id DESC',[(int)$actor['id']]);
}
function write_token(PDO $db, array $actor, string $action, array $d): array {
    // Tokens cannot mint other tokens. Each user manages tokens for their own browser account.
    if (!empty($_SERVER['HTTP_AUTHORIZATION']) || !empty($_SERVER['REDIRECT_HTTP_AUTHORIZATION'])) fail('Manage desktop tokens in the authenticated website Settings.',403,'forbidden');
    $user=(int)$actor['id'];
    if ($action==='revoke') {
        $id=id_field($d['id'] ?? null,'Token');
        statement($db,'UPDATE api_tokens SET revoked_at=? WHERE id=? AND user_id=? AND revoked_at IS NULL',[now_iso(),$id,$user]);
        return ['id'=>$id,'message'=>'Token revoked.'];
    }
    if ($action!=='create') fail('Unknown token action.',400);
    $days=integer_field($d['days'] ?? 90, 'Days until expiry',1,365);
    $token='ml_'.bin2hex(random_bytes(32));
    $expires=gmdate('Y-m-d\TH:i:s\Z',time()+$days*86400);
    $id=insert_row($db,'api_tokens',['user_id'=>$user,'label'=>text_field($d['label'] ?? 'Windows desktop','Token label',100,true),'token_hash'=>hash('sha256',$token),'created_at'=>now_iso(),'expires_at'=>$expires]);
    return ['id'=>$id,'token'=>$token,'expires_at'=>$expires,'message'=>'Copy this token now. It will not be shown again.'];
}
function write_settings(PDO $db, string $action, array $d): array {
    if ($action!=='update') fail('Unknown settings action.',400);
    $site=text_field($d['site_name'] ?? settings($db)['site_name'],'Site name',100,true);
    update_row($db,'app_settings',1,['site_name'=>$site,'github_repo'=>clean_repo($d['github_repo'] ?? '')]);
    return ['message'=>'Workspace settings saved.'];
}
function workspace_state(PDO $db, array $actor): array {
    $fleet=fleet_state($db);
    $assigned=assigned_vehicles($db,(int)$actor['id']);
    $assignment=mobile_assignment($db,(int)$actor['id']);
    $admin=is_admin($actor);
    $inspections=document_list($db,'inspection');
    if (!$admin) {
        $visible=static fn($row)=>in_array((int)$row['vehicle_id'],$assigned,true);
        $fleet['vehicles']=array_values(array_filter($fleet['vehicles'],static fn($row)=>in_array((int)$row['id'],$assigned,true)));
        $fleet['trips']=array_values(array_filter($fleet['trips'],$visible));
        $inspections=array_values(array_filter($inspections,$visible));
        $fleet['totals']['trip_count']=count($fleet['trips']);
        $fleet['totals']['distance']=array_sum(array_column($fleet['trips'],'distance'));
        foreach (['expenses','invoices','mechanics'] as $key) $fleet[$key]=[];
        unset($fleet['totals']['debt'],$fleet['totals']['expenses']);
        foreach ($fleet['drivers'] as &$driver) $driver=array_intersect_key($driver,array_flip(['id','name','active']));
        unset($driver);
    }
    return [...$fleet, 'live_tracking'=>true,'trip_routes'=>true,'trip_metrics'=>true, 'version'=>installed_version(),'actor'=>$actor,'mobile_assignment'=>$assignment,'today'=>today_iso(),'week_start'=>monday(today_iso()),
      'inspections'=>$inspections,'sales'=>$admin?document_list($db,'sale'):[],'templates'=>$admin?template_list($db):[],'demo'=>preview_mode(),
      'options'=>['categories'=>EXPENSE_CATEGORIES,'record_kinds'=>RECORD_KINDS,'views'=>VIEW_TYPES,'checklist'=>MOBILE_CHECKLIST,'legacy_checklist'=>CHECKLIST,'results'=>RESULTS,'issue_states'=>ISSUE_STATES,
          'currencies'=>CURRENCIES,'disclosures'=>DISCLOSURES,'titles'=>TITLE_STATES,'warranties'=>WARRANTY_STATES,'payment_states'=>PAYMENT_STATES]];
}
function save_resource(PDO $db, array $actor, array $payload): array {
    $entity=text_field($payload['entity'] ?? '', 'Resource',30,true);
    $action=text_field($payload['action'] ?? '', 'Action',30,true);
    $d=$payload['data'] ?? [];
    if (!is_array($d)) fail('Data must be an object.',400);
    $account=require_row($db,'users',(int)$actor['id'],'Account');
    if (!(int)$account['enabled']) fail('This account is disabled.',403,'forbidden');
    $actor['role']=$account['role'];
    if (!empty($actor['mobile_session']) && in_array($entity,['trip','inspection','expense'],true) &&
        in_array($action,['create','draft','submit'],true)) {
        $assignment=require_mobile_assignment($db,(int)$actor['id']);
        require_vehicle_access($db,$actor,id_field($d['vehicle_id'] ?? null,'Vehicle'));
        if ($entity==='inspection' && !empty($d['id'])) {
            require_vehicle_access($db,$actor,document_row($db,id_field($d['id'],'Inspection'),'inspection')['vehicle_id']);
        }
        if ($entity==='expense') {
            $d['description']='Driver: '.$assignment['driver_name'];
        } else {
            $d['driver_id']=$assignment['driver_id'];
            if ($entity==='inspection') $d['inspector_name']=$assignment['driver_name'];
        }
    }
    $fuelReceipt=$entity==='photo' && $action==='upload' && ($d['owner_kind'] ?? '')==='fuel';
    if ($fuelReceipt) {
        $expense=fuel_receipt_expense($db,id_field($d['owner_id'] ?? null,'Fuel expense'));
        require_vehicle_access($db,$actor,$expense['vehicle_id']);
    }
    if (!is_admin($actor)) {
        $allowed=match ($entity) {
            'trip'=>$action==='create',
            'expense'=>!empty($actor['mobile_session']) && $action==='create' && ($d['category'] ?? '')==='Fuel',
            'inspection'=>in_array($action,['draft','submit','revise'],true),
            'issue'=>$action==='update',
            'photo'=>$fuelReceipt || ($action==='upload' && ($d['owner_kind'] ?? '')==='inspection'),
            'token'=>in_array($action,['create','revoke'],true),
            default=>false,
        };
        if (!$allowed) require_admin($actor);
        if ($entity==='trip') require_vehicle_access($db,$actor,id_field($d['vehicle_id'] ?? null,'Vehicle'));
        if ($entity==='inspection') {
            $id=id_field($d['id'] ?? null,'Inspection',false);
            if ($id) require_vehicle_access($db,$actor,document_row($db,$id,'inspection')['vehicle_id']);
            if (!$id || $action!=='revise') require_vehicle_access($db,$actor,id_field($d['vehicle_id'] ?? null,'Vehicle'));
        }
        if ($entity==='issue' || ($entity==='photo' && !$fuelReceipt)) {
            $id=$entity==='issue'
                ? (int)require_row($db,'inspection_issues',id_field($d['id'] ?? null,'Finding'),'Finding')['document_id']
                : id_field($d['owner_id'] ?? null,'Inspection');
            require_vehicle_access($db,$actor,document_row($db,$id,'inspection')['vehicle_id']);
        }
    }
    return match ($entity) {
        'account'=>write_account($db,$actor,$action,$d),'vehicle'=>write_vehicle($db,$action,$d),'trip'=>write_trip($db,$action,$d),'expense'=>write_expense($db,$action,$d),
        'driver'=>write_driver($db,$action,$d),'mechanic'=>write_mechanic($db,$action,$d),'invoice'=>write_invoice($db,$action,$d),
        'inspection','sale'=>write_document($db,$actor,$entity,$action,$d),
        'issue'=>$action==='update' ? write_issue($db,$actor,$d) : fail('Unknown issue action.',400),
        'photo'=>$action==='upload' ? write_photo($db,$d) : fail('Unknown photo action.',400),
        'template'=>write_template($db,$action,$d),'settings'=>write_settings($db,$action,$d),'token'=>write_token($db,$actor,$action,$d),
        default=>fail('Unknown resource.',404,'not_found'),
    };
}
function export_csv(PDO $db, string $entity, array $q, array $actor): never {
    $state=fleet_state($db); $isTrip=$entity==='trip';
    $date=$isTrip?'trip_date':'expense_date';
    $list=filter_fleet_rows($state[$isTrip?'trips':'expenses'],$q,$date);
    if (!is_admin($actor)) {
        $assigned=assigned_vehicles($db,(int)$actor['id']);
        $list=array_filter($list,static fn($row)=>in_array((int)$row['vehicle_id'],$assigned,true));
    }
    $unit=$state['settings']['unit']; $currency=$state['settings']['currency'];
    header('Content-Type: text/csv; charset=utf-8');
    header('Content-Disposition: attachment; filename="motorlog-'.$entity.'s.csv"');
    $out=fopen('php://output','w');
    fwrite($out,"\xEF\xBB\xBF");
    $cast=static function(mixed $v): string { $s=(string)($v ?? ''); return preg_match('/^\s*[=+\-@]|^[\t\r\n]/u',$s) ? "'".$s : $s; };
    $cols=$isTrip ? ['Date','Vehicle','Driver','Start ('.$unit.')','End ('.$unit.')','Distance ('.$unit.')','Purpose','Notes'] : ['Date','Vehicle','Category','Vendor','Description','Amount ('.$currency.')','Odometer ('.$unit.')','Gallons (US)','Price per gallon','Full tank','MPG (US)','Fuel interval','Linked invoice ID'];
    fputcsv($out,$cols,',','"','');
    foreach ($list as $r) {
        $cells=$isTrip?[$r[$date],$r['vehicle_name'],$r['driver_name'],$r['start_odometer'],$r['end_odometer'],$r['distance'],$r['purpose'],$r['notes']]:
            [$r[$date],$r['vehicle_name'],$r['category'],$r['vendor'],$r['description'],$r['amount'],$r['odometer'],$r['gallons'],$r['price_per_gallon'],$r['full_tank'],$r['mpg'],$r['fuel_interval'],$r['invoice_id']];
        fputcsv($out,array_map($cast,$cells),',','"','');
    }
    fclose($out);
    exit;
}
