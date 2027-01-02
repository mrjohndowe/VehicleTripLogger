<?php
declare(strict_types=1);

function is_admin(array $actor): bool { return ($actor['role'] ?? '')==='admin'; }

function require_admin(array $actor): void {
    if (!is_admin($actor)) fail('This action requires an administrator.',403,'forbidden');
}

function assigned_vehicles(PDO $db, int $user): array {
    return array_map('intval',array_column(rows($db,'SELECT vehicle_id FROM user_vehicles WHERE user_id=? ORDER BY vehicle_id',[$user]),'vehicle_id'));
}

function mobile_assignment(PDO $db, int $user): ?array {
    $assigned=assigned_vehicles($db,$user);
    $driver=one($db,'SELECT d.id,d.name FROM users u JOIN drivers d ON d.id=u.driver_id WHERE u.id=? AND d.active=1',[$user]);
    return count($assigned)===1 && $driver ? [
        'vehicle_id'=>$assigned[0], 'driver_id'=>(int)$driver['id'], 'driver_name'=>$driver['name'],
    ] : null;
}

function require_mobile_assignment(PDO $db, int $user): array {
    return mobile_assignment($db,$user)
        ?? fail('Ask a Motorlog administrator to link an active driver and assign exactly one vehicle to your account.',403,'assignment_required');
}

function require_vehicle_access(PDO $db, array $actor, mixed $vehicle): void {
    if (!empty($actor['mobile_session']) && (int)$vehicle!==require_mobile_assignment($db,(int)$actor['id'])['vehicle_id']) {
        fail('This vehicle is not assigned to your mobile account.',403,'vehicle_forbidden');
    }
    if (!is_admin($actor) && !in_array((int)$vehicle,assigned_vehicles($db,(int)$actor['id']),true)) {
        fail('This vehicle is not assigned to your account.',403,'vehicle_forbidden');
    }
}

function account_list(PDO $db): array {
    $accounts=rows($db,'SELECT id,username,display_name,role,enabled,driver_id FROM users ORDER BY display_name,id');
    foreach ($accounts as &$account) $account['vehicle_ids']=assigned_vehicles($db,(int)$account['id']);
    return $accounts;
}

function write_account(PDO $db, array $actor, string $action, array $data): array {
    require_admin($actor);
    if (!in_array($action,['create','update'],true)) fail('Unknown account action.',400);
    $role=choice_field($data['role'] ?? '',['admin','user'],'Role');
    $name=text_field($data['display_name'] ?? '', 'Display name',120,true);
    $password=$data['password'] ?? '';
    if (!is_string($password) || (($action==='create' || $password!=='') &&
        (strlen($password)<12 || strlen($password)>72 || str_contains($password,"\0")))) {
        fail('Enter a password between 12 and 72 bytes.');
    }
    $fields=['display_name'=>$name,'role'=>$role];
    if (array_key_exists('driver_id',$data)) {
        $driver=id_field($data['driver_id'],'Driver',false);
        if ($driver!==null) require_row($db,'drivers',$driver,'Driver');
        $fields['driver_id']=$driver;
    }
    $vehicles=$data['vehicle_ids'] ?? null;
    if ($vehicles!==null) {
        if (!is_array($vehicles) || !array_is_list($vehicles)) fail('Choose the vehicles assigned to this account.');
        $vehicles=array_unique(array_map(static fn($vehicle)=>vehicle_link($db,$vehicle),$vehicles));
    }
    if ($password!=='') $fields['password_hash']=password_hash($password,PASSWORD_DEFAULT);
    if ($action==='create') {
        $username=strtolower(text_field($data['username'] ?? '', 'Username',100,true));
        if (!preg_match('/^[a-z0-9][a-z0-9._-]*$/D',$username)) fail('Use letters, numbers, periods, underscores or hyphens for the username.');
        if (val($db,'SELECT id FROM users WHERE username=?',[$username])) fail('This username is already in use.',409);
        $id=insert_row($db,'users',[...$fields,'username'=>$username,'enabled'=>1,'created_at'=>now_iso()]);
    } else {
        $id=id_field($data['id'] ?? null,'Account');
        $old=require_row($db,'users',$id,'Account');
        $fields['enabled']=bool_field($data['enabled'] ?? $old['enabled']) ? 1 : 0;
        if ($id===(int)$actor['id'] && ($role!=='admin' || !$fields['enabled'])) fail('You cannot disable your own account or remove your own administrator role.');
        update_row($db,'users',$id,$fields);
        if (!$fields['enabled'] || $password!=='') statement($db,'UPDATE api_tokens SET revoked_at=? WHERE user_id=? AND revoked_at IS NULL',[now_iso(),$id]);
    }
    if ($vehicles!==null) {
        statement($db,'DELETE FROM user_vehicles WHERE user_id=?',[$id]);
        foreach ($vehicles as $vehicle) insert_row($db,'user_vehicles',['user_id'=>$id,'vehicle_id'=>$vehicle]);
    }
    if ($role==='user') {
        statement($db,'DELETE FROM vehicle_live WHERE user_id=? AND NOT EXISTS (SELECT 1 FROM user_vehicles WHERE user_id=? AND vehicle_id=vehicle_live.vehicle_id)',[$id,$id]);
    }
    return ['id'=>$id,'message'=>'Account saved.'];
}

function live_vehicles(PDO $db, ?int $vehicle = null): array {
    $cutoff=(int)(microtime(true)*1000)-45_000;
    $sql='SELECT vehicle_id,latitude,longitude,speed,bearing,declination,travel_mode,sampled_ms,received_at FROM vehicle_live WHERE sampled_ms>=?';
    return $vehicle===null ? rows($db,$sql.' ORDER BY vehicle_id',[$cutoff]) : rows($db,$sql.' AND vehicle_id=?',[$cutoff,$vehicle]);
}

function save_live_vehicle(PDO $db, array $actor, array $data): array {
    $id=vehicle_link($db,$data['vehicle_id'] ?? null);
    $sample=integer_field($data['sampled_ms'] ?? null,'Location sample time',1,253402300799999);
    $now=(int)(microtime(true)*1000);
    if ($sample<$now-45_000 || $sample>$now+15_000) fail('The GPS sample is too old or the phone clock is out of sync.');
    $latitude=live_number($data['latitude'] ?? null,-90,90,'Latitude');
    $longitude=live_number($data['longitude'] ?? null,-180,180,'Longitude');
    $speed=isset($data['speed']) ? live_number($data['speed'],0,200,'Speed') : null;
    $bearing=isset($data['bearing']) ? live_number($data['bearing'],0,360,'Bearing') : null;
    $declination=isset($data['declination']) ? live_number($data['declination'],-180,180,'Magnetic declination') : null;
    $mode=$data['travel_mode'] ?? null;
    if ($mode!==null && !in_array($mode,['walking','vehicle','cycling'],true)) fail('Invalid travel mode.');
    $published=false;
    $db->beginTransaction();
    try {
        $db->exec('UPDATE app_settings SET id=id WHERE id=1');
        $active=require_row($db,'users',(int)$actor['id'],'Account');
        if (!(int)$active['enabled']) fail('This account is disabled.',403,'forbidden');
        require_vehicle_access($db,[...$active,'mobile_session'=>$actor['mobile_session'] ?? false],$id);
        $old=one($db,'SELECT * FROM vehicle_live WHERE vehicle_id=?',[$id]);
        if (!$old || (int)$old['sampled_ms']<$sample) {
            if ($bearing===null && $old && (int)$old['user_id']===(int)$actor['id'] &&
                $sample-(int)$old['sampled_ms']<=45_000 && ($speed===null || $speed>=1.5)) {
                $bearing=live_course((float)$old['latitude'],(float)$old['longitude'],$latitude,$longitude);
            }
            $fields=['user_id'=>(int)$actor['id'],'latitude'=>$latitude,'longitude'=>$longitude,'speed'=>$speed,
                'bearing'=>$bearing,'declination'=>$declination,'travel_mode'=>$mode,'sampled_ms'=>$sample,'received_at'=>now_iso()];
            if ($old) statement($db,'DELETE FROM vehicle_live WHERE vehicle_id=?',[$id]);
            insert_row($db,'vehicle_live',['vehicle_id'=>$id,...$fields]);
            save_live_zone_entries($db,$old,(int)$actor['id'],$id,$latitude,$longitude,$sample);
            $published=true;
        }
        $db->commit();
    } catch (Throwable $e) { if ($db->inTransaction()) $db->rollBack(); throw $e; }
    return ['message'=>'Location received.','published'=>$published];
}

function create_live_zone(PDO $db, array $actor, array $data): array {
    require_admin($actor);
    $name=trim(is_string($data['name'] ?? null) ? $data['name'] : '');
    if ($name==='' || strlen($name)>100) fail('Enter a zone name of up to 100 bytes.');
    $latitude=live_number($data['latitude'] ?? null,-90,90,'Latitude');
    $longitude=live_number($data['longitude'] ?? null,-180,180,'Longitude');
    $radius=integer_field($data['radius_m'] ?? null,'Zone radius',50,5000);
    $cooldown=integer_field($data['cooldown_minutes'] ?? 15,'Alert cooldown',0,1440);
    $id=insert_row($db,'live_zones',['name'=>$name,'latitude'=>$latitude,'longitude'=>$longitude,'radius_m'=>$radius,'cooldown_minutes'=>$cooldown]);
    return ['id'=>$id,'name'=>$name];
}

function live_zone_distance(float $lat, float $lon, array $zone): float {
    $from=deg2rad($lat);
    $to=deg2rad((float)$zone['latitude']);
    $delta=deg2rad((float)$zone['longitude']-$lon);
    $arc=sin(($to-$from)/2)**2+cos($from)*cos($to)*sin($delta/2)**2;
    return 12_742_000*asin(min(1,sqrt(max(0,$arc))));
}

function save_live_zone_entries(PDO $db, ?array $previous, int $userId, int $vehicleId, float $lat, float $lon, int $sample): void {
    if (!$previous || (int)$previous['user_id']!==$userId || $sample-(int)$previous['sampled_ms']>45_000) return;
    foreach (rows($db,'SELECT * FROM live_zones ORDER BY id') as $zone) {
        $radius=(int)$zone['radius_m'];
        if (live_zone_distance($lat,$lon,$zone)>$radius ||
            live_zone_distance((float)$previous['latitude'],(float)$previous['longitude'],$zone)<=$radius) continue;
        $zoneId=(int)$zone['id'];
        $last=one($db,'SELECT notified_ms FROM live_zone_notified WHERE zone_id=? AND user_id=?',[$zoneId,$userId]);
        if ($last && $sample-(int)$last['notified_ms']<(int)$zone['cooldown_minutes']*60_000) continue;
        if ($last) {
            statement($db,'UPDATE live_zone_notified SET notified_ms=? WHERE zone_id=? AND user_id=?',[$sample,$zoneId,$userId]);
        } else {
            insert_row($db,'live_zone_notified',['zone_id'=>$zoneId,'user_id'=>$userId,'notified_ms'=>$sample]);
        }
        $driver=require_row($db,'users',$userId,'Account');
        $vehicle=require_row($db,'vehicles',$vehicleId,'Vehicle');
        insert_row($db,'live_zone_entries',[
            'zone_name'=>$zone['name'], 'driver_name'=>mobile_assignment($db,$userId)['driver_name'] ?? $driver['display_name'],
            'vehicle_name'=>vehicle_name($vehicle), 'entered_at'=>now_iso(),
        ]);
    }
}

function live_course(float $fromLat, float $fromLon, float $toLat, float $toLon): ?float {
    $a=deg2rad($fromLat); $b=deg2rad($toLat);
    $lon=deg2rad($toLon-$fromLon);
    $y=sin($lon)*cos($b);
    $x=cos($a)*sin($b)-sin($a)*cos($b)*cos($lon);
    $arc=2*asin(min(1,sqrt(sin(($b-$a)/2)**2+cos($a)*cos($b)*sin($lon/2)**2)));
    if (6_371_000*$arc<10) return null;
    return fmod(rad2deg(atan2($y,$x))+360,360);
}

function live_number(mixed $value, float $minimum, float $maximum, string $label): float {
    if ((!is_int($value) && !is_float($value)) || !is_finite((float)$value) || $value<$minimum || $value>$maximum) fail("$label is out of range.");
    return (float)$value;
}
