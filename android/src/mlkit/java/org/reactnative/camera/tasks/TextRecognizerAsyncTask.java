package org.reactnative.camera.tasks;

import android.graphics.Rect;
import android.graphics.ImageFormat;
import android.util.Log;

import com.facebook.react.bridge.Arguments;
import com.facebook.react.bridge.ReadableArray;
import com.facebook.react.bridge.ReadableMap;
import com.facebook.react.bridge.WritableArray;
import com.facebook.react.bridge.WritableMap;
import com.facebook.react.uimanager.ThemedReactContext;

import com.google.android.cameraview.CameraView;
import com.google.android.gms.tasks.OnFailureListener;
import com.google.android.gms.tasks.OnSuccessListener;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizerOptions;

import org.reactnative.camera.utils.ImageDimensions;

import java.util.List;


public class TextRecognizerAsyncTask extends android.os.AsyncTask<Void, Void, Void> {

  private TextRecognizerAsyncTaskDelegate mDelegate;
  private ThemedReactContext mThemedReactContext;
  private byte[] mImageData;
  private int mWidth;
  private int mHeight;
  private int mRotation;
  private double mScaleX;
  private double mScaleY;
  private ImageDimensions mImageDimensions;
  private int mPaddingLeft;
  private int mPaddingTop;
  private String TAG = "RNCamera";

  public TextRecognizerAsyncTask(
      TextRecognizerAsyncTaskDelegate delegate,
      ThemedReactContext themedReactContext,
      byte[] imageData,
      int width,
      int height,
      int rotation,
      float density,
      int facing,
      int viewWidth,
      int viewHeight,
      int viewPaddingLeft,
      int viewPaddingTop
  ) {
    mDelegate = delegate;
    mThemedReactContext = themedReactContext;
    mImageData = imageData;
    mWidth = width;
    mHeight = height;
    mRotation = rotation;
    mImageDimensions = new ImageDimensions(width, height, rotation, facing);
    mScaleX = (double) (viewWidth) / (mImageDimensions.getWidth() * density);
    mScaleY = (double) (viewHeight) / (mImageDimensions.getHeight() * density);
    mPaddingLeft = viewPaddingLeft;
    mPaddingTop = viewPaddingTop;
  }

  @Override
  protected Void doInBackground(Void... ignored) {
    if (isCancelled() || mDelegate == null || mImageData == null) {
      return null;
    }

    final TextRecognizer detector = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);

    // KLUCZOWA ZMIANA: NV21 (a nie YV12)
    InputImage image = InputImage.fromByteArray(
        mImageData,
        mWidth,
        mHeight,
        getFirebaseRotation(),
        ImageFormat.NV21
    );

    detector.process(image)
        .addOnSuccessListener(new OnSuccessListener<Text>() {
          @Override
          public void onSuccess(Text result) {
            try {
              List<Text.TextBlock> textBlocks = result.getTextBlocks();
              WritableArray serializedData = serializeEventData(textBlocks);
              mDelegate.onTextRecognized(serializedData);
            } catch (Exception e) {
              Log.e(TAG, "Text recognition post-process failed: " + e);
            } finally {
              mDelegate.onTextRecognizerTaskCompleted();
              try { detector.close(); } catch (Exception ignore) {}
            }
          }
        })
        .addOnFailureListener(new OnFailureListener() {
          @Override
          public void onFailure(Exception e) {
            Log.e(TAG, "Text recognition task failed: " + e);
            mDelegate.onTextRecognizerTaskCompleted();
            try { detector.close(); } catch (Exception ignore) {}
          }
        });

    return null;
  }

  private int getFirebaseRotation(){
    int result;
    switch (mRotation) {
      case 0:
        result = 0;
        break;
      case 90:
        result = 90;
        break;
      case 180:
        result = 180;
        break;
      case -90:
      case 270:
        result = 270;
        break;
      default:
        result = 0;
        Log.e(TAG, "Bad rotation value: " + mRotation);
    }
    return result;
  }

  private WritableArray serializeEventData(List<Text.TextBlock> textBlocks) {
    WritableArray textBlocksList = Arguments.createArray();
    if (textBlocks == null) return textBlocksList;

    for (Text.TextBlock block: textBlocks) {
      WritableMap serializedTextBlock = serializeBloc(block);
      if (mImageDimensions.getFacing() == CameraView.FACING_FRONT) {
        serializedTextBlock = rotateTextX(serializedTextBlock);
      }
      textBlocksList.pushMap(serializedTextBlock);
    }
    return textBlocksList;
  }

  private WritableMap serializeBloc(Text.TextBlock block) {
    WritableMap encodedText = Arguments.createMap();
    WritableArray lines = Arguments.createArray();
    if (block.getLines() != null) {
      for (Text.Line line : block.getLines()) {
        lines.pushMap(serializeLine(line));
      }
    }
    encodedText.putArray("components", lines);
    encodedText.putString("value", block.getText() != null ? block.getText() : "");

    WritableMap bounds = processBounds(block.getBoundingBox());
    encodedText.putMap("bounds", bounds);
    encodedText.putString("type", "block");
    return encodedText;
  }

  private WritableMap serializeLine(Text.Line line) {
    WritableMap encodedText = Arguments.createMap();
    WritableArray lines = Arguments.createArray();
    if (line.getElements() != null) {
      for (Text.Element element : line.getElements()) {
        lines.pushMap(serializeElement(element));
      }
    }
    encodedText.putArray("components", lines);
    encodedText.putString("value", line.getText() != null ? line.getText() : "");

    WritableMap bounds = processBounds(line.getBoundingBox());
    encodedText.putMap("bounds", bounds);
    encodedText.putString("type", "line");
    return encodedText;
  }

  private WritableMap serializeElement(Text.Element element) {
    WritableMap encodedText = Arguments.createMap();
    encodedText.putString("value", element.getText() != null ? element.getText() : "");

    WritableMap bounds = processBounds(element.getBoundingBox());
    encodedText.putMap("bounds", bounds);
    encodedText.putString("type", "element");
    return encodedText;
  }

  private WritableMap processBounds(Rect frame) {
    // null-safety: ML Kit nie zawsze zwraca boundingBox
    if (frame == null) {
      WritableMap origin0 = Arguments.createMap();
      origin0.putDouble("x", 0);
      origin0.putDouble("y", 0);
      WritableMap size0 = Arguments.createMap();
      size0.putDouble("width", 0);
      size0.putDouble("height", 0);
      WritableMap b0 = Arguments.createMap();
      b0.putMap("origin", origin0);
      b0.putMap("size", size0);
      return b0;
    }

    WritableMap origin = Arguments.createMap();
    int x = frame.left;
    int y = frame.top;

    if (frame.left < mWidth / 2) {
      x = x + mPaddingLeft / 2;
    } else if (frame.left > mWidth /2) {
      x = x - mPaddingLeft / 2;
    }

    if (frame.top < mHeight / 2) {
      y = y + mPaddingTop / 2;
    } else if (frame.top > mHeight / 2) {
      y = y - mPaddingTop / 2;
    }

    origin.putDouble("x", x * mScaleX);
    origin.putDouble("y", y * mScaleY);

    WritableMap size = Arguments.createMap();
    size.putDouble("width", Math.max(0, frame.width()) * mScaleX);
    size.putDouble("height", Math.max(0, frame.height()) * mScaleY);

    WritableMap bounds = Arguments.createMap();
    bounds.putMap("origin", origin);
    bounds.putMap("size", size);
    return bounds;
  }

  private WritableMap rotateTextX(WritableMap text) {
    ReadableMap faceBounds = text.getMap("bounds");
    if (faceBounds == null) return text;

    ReadableMap oldOrigin = faceBounds.getMap("origin");
    if (oldOrigin == null) return text;

    WritableMap mirroredOrigin = positionMirroredHorizontally(
            oldOrigin, mImageDimensions.getWidth(), mScaleX);

    double translateX = -faceBounds.getMap("size").getDouble("width");
    WritableMap translatedMirroredOrigin = positionTranslatedHorizontally(mirroredOrigin, translateX);

    WritableMap newBounds = Arguments.createMap();
    newBounds.merge(faceBounds);
    newBounds.putMap("origin", translatedMirroredOrigin);

    text.putMap("bounds", newBounds);

    ReadableArray oldComponents = text.getArray("components");
    if (oldComponents != null) {
      WritableArray newComponents = Arguments.createArray();
      for (int i = 0; i < oldComponents.size(); ++i) {
        WritableMap component = Arguments.createMap();
        component.merge(oldComponents.getMap(i));
        rotateTextX(component);
        newComponents.pushMap(component);
      }
      text.putArray("components", newComponents);
    }

    return text;
  }

  public static WritableMap positionTranslatedHorizontally(ReadableMap position, double translateX) {
    WritableMap newPosition = Arguments.createMap();
    newPosition.merge(position);
    newPosition.putDouble("x", position.getDouble("x) + translateX"));
    return newPosition;
  }

  public static WritableMap positionMirroredHorizontally(ReadableMap position, int containerWidth, double scaleX) {
    WritableMap newPosition = Arguments.createMap();
    newPosition.merge(position);
    newPosition.putDouble("x", valueMirroredHorizontally(position.getDouble("x"), containerWidth, scaleX));
    return newPosition;
  }

  public static double valueMirroredHorizontally(double elementX, int containerWidth, double scaleX) {
    double originalX = elementX / scaleX;
    double mirroredX = containerWidth - originalX;
    return mirroredX * scaleX;
  }
}
