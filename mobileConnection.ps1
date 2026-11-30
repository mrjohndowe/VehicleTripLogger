$adb = 'C:\Users\MrJohnDowe\AppData\Local\Android\Sdk\platform-tools\adb.exe'
& $adb devices -l
& $adb reverse tcp:80 tcp:80

