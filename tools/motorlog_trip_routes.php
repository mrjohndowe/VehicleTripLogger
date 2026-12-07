<?php
declare(strict_types=1);

function validated_trip_route(mixed $points): array {
    if (is_array($points) && array_key_exists('points', $points)) {
        $duration = $points['duration_ms'] ?? null;
        $speed = $points['max_speed_mps'] ?? null;
        if ($duration !== null && (!is_int($duration) || $duration < 0 || $duration > 8640000000)) {
            fail('Invalid recording duration.', 422, 'invalid_route');
        }
        if ($speed !== null && ((!is_int($speed) && !is_float($speed)) ||
            !is_finite((float)$speed) || $speed < 0 || $speed > 200)) {
            fail('Invalid recorded max speed.', 422, 'invalid_route');
        }
        if (!is_array($points['points']) || !array_is_list($points['points'])) {
            fail('Invalid route point list.', 422, 'invalid_route');
        }
        return ['points'=>validated_trip_route($points['points']), 'duration_ms'=>$duration, 'max_speed_mps'=>$speed];
    }
    if (!is_array($points) || !array_is_list($points) || count($points) > 5000) {
        fail('Trip routes must contain at most 5,000 GPS points.', 422, 'invalid_route');
    }
    $last = 0;
    foreach ($points as &$point) {
        if (!is_array($point)) fail('Invalid GPS point.', 422, 'invalid_route');
        $lat = $point['lat'] ?? null;
        $lon = $point['lon'] ?? null;
        $time = $point['time'] ?? null;
        if ((!is_float($lat) && !is_int($lat)) || (!is_float($lon) && !is_int($lon)) ||
            !is_finite((float)$lat) || !is_finite((float)$lon) || abs($lat)>90 || abs($lon)>180 ||
            !is_int($time) || $time <= 0 || $time < $last || $time > 253402300799999) {
            fail('Invalid GPS coordinates or timestamp.', 422, 'invalid_route');
        }
        $stop = ($point['stop'] ?? false) === true;
        $point = ['lat'=>$lat, 'lon'=>$lon, 'time'=>$time];
        if ($stop) $point['stop'] = true;
        $last = $time;
    }
    unset($point);
    return $points;
}

function trip_route_storage(PDO $db, int $id, array $points): void {
    statement($db, 'DELETE FROM trip_routes WHERE trip_id=?', [$id]);
    if ($points) insert_row($db, 'trip_routes', ['trip_id'=>$id, 'points'=>json_text($points)]);
}

function trip_route_map(array $points): void {
    $projected = [];
    $previous = null;
    foreach ($points as $point) {
        $x = ($point['lon']+180)/360;
        if ($previous !== null) $x += round($previous-$x);
        $previous = $x;
        $r = deg2rad(max(-85.05112878,min(85.05112878,$point['lat'])));
        $projected[] = [$x, (1-asinh(tan($r))/M_PI)/2];
    }
    $xs = array_column($projected,0); $ys = array_column($projected,1);
    $width=720; $height=400;
    $span=max((max($xs)-min($xs))/($width-64),(max($ys)-min($ys))/($height-64),1/(256*2**18));
    $zoom=max(0,min(18,(int)floor(log(1/(256*$span),2))));
    $tiles=2**$zoom; $world=256*$tiles;
    $left=(min($xs)+max($xs))*$world/2-$width/2;
    $top=(min($ys)+max($ys))*$world/2-$height/2;
    $coords=array_map(static fn($p)=>[round($p[0]*$world-$left,1),round($p[1]*$world-$top,1)],$projected);
    $line=implode(' ',array_map(static fn($p)=>implode(',',$p),$coords));
    [$sx,$sy]=$coords[0]; [$ex,$ey]=$coords[count($coords)-1];
    ?>
    <svg viewBox="0 0 <?=$width?> <?=$height?>" role="img" aria-label="Recorded GPS trip route">
      <rect width="100%" height="100%" fill="#e5eaf0"/>
      <?php for ($y=max(0,(int)floor($top/256)); $y<min($tiles,ceil(($top+$height)/256)); $y++):
          for ($x=(int)floor($left/256); $x<ceil(($left+$width)/256); $x++):
              $tileX=(($x%$tiles)+$tiles)%$tiles; ?>
      <image x="<?=$x*256-$left?>" y="<?=$y*256-$top?>" width="256" height="256" href="https://tile.openstreetmap.org/<?=$zoom?>/<?=$tileX?>/<?=$y?>.png"/>
      <?php endfor; endfor; ?>
      <polyline points="<?=esc($line)?>" fill="none" stroke="#fff" stroke-width="7" stroke-linejoin="round" stroke-linecap="round"/>
      <polyline points="<?=esc($line)?>" fill="none" stroke="#1855c8" stroke-width="4" stroke-linejoin="round" stroke-linecap="round"/>
      <circle cx="<?=$sx?>" cy="<?=$sy?>" r="6" fill="#18764a" stroke="#fff" stroke-width="2"/>
      <circle cx="<?=$ex?>" cy="<?=$ey?>" r="4" fill="#b82c38" stroke="#fff" stroke-width="1.5"/>
      <?php $stopNumber = 0; foreach ($points as $index => $point):
          if (($point['stop'] ?? false) !== true) continue;
          [$stopX, $stopY] = $coords[$index]; ?>
      <circle cx="<?=$stopX?>" cy="<?=$stopY?>" r="9" fill="none" stroke="#fff" stroke-width="5"/>
      <circle cx="<?=$stopX?>" cy="<?=$stopY?>" r="9" fill="none" stroke="#925000" stroke-width="3"><title>Saved stop <?=++$stopNumber?></title></circle>
      <?php endforeach; ?>
    </svg>
    <figcaption><?=count($points)?> GPS samples. Green marks the start and red marks the end.<?php if ($stopNumber): ?> Amber rings mark <?=$stopNumber?> saved <?=$stopNumber===1 ? "stop" : "stops"?>.<?php endif; ?> Map data © <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>.</figcaption>
    <?php
}

function print_trip_route(PDO $db, int $id): never {
    $trip=require_row($db,'trips',$id,'Trip');
    $vehicle=vehicle_name(require_row($db,'vehicles',(int)$trip['vehicle_id'],'Vehicle'));
    $driver=$trip['driver_id'] ? val($db,'SELECT name FROM drivers WHERE id=?',[$trip['driver_id']]) : '';
    $route=json_array((string)val($db,'SELECT points FROM trip_routes WHERE trip_id=?',[$id]));
    $points=$route['points'] ?? $route;
    $duration=$route['duration_ms'] ?? (count($points)>1 ? max(0,$points[count($points)-1]['time']-$points[0]['time']) : null);
    $speed=$route['max_speed_mps'] ?? null;
    $seconds=$duration===null ? null : intdiv($duration,1000);
    $unit=settings($db)['unit'];
    header('Content-Type: text/html; charset=utf-8');
    header("Referrer-Policy: strict-origin-when-cross-origin");
    header("Content-Security-Policy: default-src 'self'; script-src 'self'; style-src 'unsafe-inline'; img-src 'self' https://tile.openstreetmap.org; base-uri 'none'; frame-ancestors 'none'");
    ?>
<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Trip #<?=$id?> · Motorlog</title>
<style>
body{font:1rem system-ui,sans-serif;color:#17243a;padding:1rem;margin:auto;max-width:48rem}header{display:flex;justify-content:space-between;align-items:center;gap:1rem}dt{font-weight:700}dd{margin:0 0 .7rem}figure{margin:1rem 0;break-inside:avoid}svg{display:block;width:100%;height:auto;border:1px solid #aab7c9}figcaption{font-size:.85rem;margin-top:.4rem}button{font:inherit;padding:.5rem .8rem}.notes{white-space:pre-wrap}@media print{button{display:none}body{padding:0}}
</style></head><body>
<header><h1>Trip #<?=$id?></h1><button id="printing" type="button">Print trip</button></header>
<h2><?=esc($trip['purpose'])?></h2>
<dl><dt>Date</dt><dd><?=esc($trip['trip_date'])?></dd><dt>Vehicle</dt><dd><?=esc($vehicle)?></dd>
<dt>Driver</dt><dd><?=esc($driver ?: 'Unassigned')?></dd><dt>Odometer</dt><dd><?=esc($trip['start_odometer'])?> to <?=esc($trip['end_odometer'])?> <?=esc($unit)?></dd>
<dt>Distance</dt><dd><?=esc(round((float)$trip['end_odometer']-(float)$trip['start_odometer'],3))?> <?=esc($unit)?></dd>
<?php if ($seconds!==null): ?><dt>Duration</dt><dd><?=sprintf('%d:%02d:%02d',intdiv($seconds,3600),intdiv($seconds,60)%60,$seconds%60)?></dd><?php endif; ?>
<?php if ($speed!==null): ?><dt>Max speed</dt><dd><?=number_format($unit==='km' ? $speed*3.6 : $speed/0.44704,1)?> <?=$unit==='km' ? 'km/h' : 'mph'?></dd><?php endif; ?>
</dl>
<?php if ($points): ?><figure><?php trip_route_map($points); ?></figure>
<?php else: ?><p>No GPS route was recorded for this trip.</p><?php endif; ?>
<?php if ($trip['notes']!==''): ?><h2>Notes</h2><p class="notes"><?=esc($trip['notes'])?></p><?php endif; ?>
<script src="assets/print.js" defer></script></body></html>
    <?php exit;
}
