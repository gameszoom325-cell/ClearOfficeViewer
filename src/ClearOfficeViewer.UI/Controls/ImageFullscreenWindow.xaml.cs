using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace ClearOfficeViewer.UI.Controls;

public partial class ImageFullscreenWindow : Window
{
    public ImageFullscreenWindow(BitmapSource bitmap, string fileName, int rotationDegrees)
    {
        InitializeComponent();
        FullImage.Source = bitmap;
        if (rotationDegrees != 0)
            FullImage.LayoutTransform = new RotateTransform(rotationDegrees);
        CaptionText.Text = $"{fileName}  ·  {bitmap.PixelWidth} × {bitmap.PixelHeight} px";
    }

    private void Window_KeyDown(object sender, KeyEventArgs e)
    {
        if (e.Key is Key.Escape or Key.F11)
        {
            Close();
            e.Handled = true;
        }
    }

    private void Exit_Click(object sender, RoutedEventArgs e) => Close();
}
