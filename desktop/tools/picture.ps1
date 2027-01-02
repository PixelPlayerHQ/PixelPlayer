# Takes a picture of the whole screen: picture.ps1 <file>
param([string]$file)
Add-Type -AssemblyName System.Drawing, System.Windows.Forms
$area = [System.Windows.Forms.SystemInformation]::VirtualScreen
$picture = New-Object System.Drawing.Bitmap $area.Width, $area.Height
$graphics = [System.Drawing.Graphics]::FromImage($picture)
$graphics.CopyFromScreen($area.Location, [System.Drawing.Point]::Empty, $area.Size)
$picture.Save($file, [System.Drawing.Imaging.ImageFormat]::Png)
