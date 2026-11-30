Your screenshot shows Logcat working correctly. I can see your message:

```
System.out    I    MainViewModel constructed
```

You also have the filter `package:mine` active, which is already a good starting point.

For your StaffPlatform project, I'd recommend learning three things first: filtering by application, filtering by log tag, and filtering by severity.

## 1. Understanding your Logcat screen

Your screenshot contains several columns:

| Column    | Example                      | Meaning                        |
| --------- | ---------------------------- | ------------------------------ |
| Timestamp | `09:22:17.322`               | When the event occurred        |
| PID-TID   | `32396-32396`                | Process ID and thread ID       |
| Tag       | `System.out`                 | Source/category of the message |
| Package   | `dev.techlabs.staffplatform` | Application producing the log  |
| Level     | `I`                          | Log severity                   |
| Message   | `MainViewModel constructed`  | Actual logged information      |

Notice that `32396-32396` has matching process and thread IDs. This is consistent with your constructor running on the application's main thread.

## 2. Filtering Logcat

The search field at the top currently contains:

```
package:mine
```

You can replace it or combine it with other filters.

Only your application

Shows logs from your app, including Android framework messages associated with its process.

package:mine

&#x20;Copy

Only MainViewModel logs

Shows messages tagged MainViewModel from your app.

package:mine tag:MainViewModel

&#x20;Copy

Warnings and errors

Shows WARN, ERROR, and higher-severity messages.

package:mine level:WARN

&#x20;Copy

Errors only

Shows ERROR and ASSERT messages.

package:mine level:ERROR

&#x20;Copy

Find constructor output

Searches the message text for your exact constructor output.

package:mine message:"MainViewModel constructed"

&#x20;Copy

Debug logs

Shows DEBUG and higher-severity messages, not exclusively DEBUG.

package:mine level:DEBUG

&#x20;Copy

Important: `level:DEBUG` means DEBUG and above. Logcat severity filters generally establish a minimum level.

## 3. Use `Log.d()` instead of `System.out.println()`

Android provides its own logging API:

```
import android.util.Log;
```

In your `MainViewModel.java`, try:

```
public class MainViewModel extends ViewModel {

    private static final String TAG = "MainViewModel";

    private final MutableLiveData<String> message =
            new MutableLiveData<>();

    public MainViewModel() {
        Log.d(TAG, "Constructor executed");
    }

    public LiveData<String> getMessage() {
        Log.d(TAG, "getMessage() called");
        return message;
    }

    public void initialize() {
        Log.d(TAG, "initialize() called");
        message.setValue("ViewModel: MVVM is working!");
    }

    public void changeMessage() {
        Log.d(TAG, "changeMessage() called");
        message.setValue("Button clicked — state updated!");
    }
}
```

Now filter Logcat using:

```
package:mine tag:MainViewModel
```

Your logs will be much cleaner.

## 4. Let's trace your actual Activity lifecycle

Add logging in `MainActivity.java` too.

```
private static final String TAG = "MainActivity";

@Override
protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

    Log.d(TAG, "onCreate() started");

    // Your existing code...
}
```

Then, inside your observer:

```
viewModel.getMessage().observe(this, message -> {
    Log.d(TAG, "LiveData observer: " + message);
    welcomeText.setText(message);
});
```

And inside your Button listener:

```
changeMessageButton.setOnClickListener(v -> {
    Log.d(TAG, "Button clicked");
    viewModel.changeMessage();
});
```

You can filter both classes together with:

```
package:mine tag~:Main(Activity|ViewModel)
```

Here, `tag~:` uses a regular expression to match either tag.

### What you should see

After launching and clicking the button, the sequence will resemble:

```
D/MainActivity:  onCreate() started
D/MainViewModel: Constructor executed
D/MainViewModel: getMessage() called

... user clicks button ...

D/MainActivity:  Button clicked
D/MainViewModel: changeMessage() called
D/MainActivity:  LiveData observer: Button clicked — state updated!
```

Because your current `MutableLiveData` has no initial value, the observer doesn't initially log a message. It logs one after `changeMessage()` calls `setValue()`.

## 5. Understanding logging levels

| Method    | Level   | Typical use                           |
| --------- | ------- | ------------------------------------- |
| `Log.v()` | VERBOSE | Very detailed execution traces        |
| `Log.d()` | DEBUG   | Development and method tracing        |
| `Log.i()` | INFO    | Significant normal application events |
| `Log.w()` | WARN    | Unexpected but recoverable conditions |
| `Log.e()` | ERROR   | Failures and exceptions               |

For your current learning phase, `Log.d()` is ideal.

For production applications, avoid logging credentials, access tokens, sensitive personal data, or payment details.

## 6. My recommended Logcat workflow

For everyday Android development, keep `package:mine` as your default filter. When investigating a specific component, add `tag:MainViewModel` or `tag:MainActivity`. When troubleshooting failures, use `level:WARN` or `level:ERROR`.

Also notice the trash icon on the left of your Logcat window. Use it to clear old messages before repeating an experiment, so you can easily distinguish a new execution from an earlier one.

### Your next experiment

I suggest we do one very specific test: prove that clicking the button executes the ViewModel method and then the LiveData observer, in that order.

Add the three `Log.d()` calls shown above, clear Logcat, click the button once, and inspect the resulting sequence.

This is the beginning of practical Android observability: instead of guessing which code executed, you're collecting evidence of the application's actual behavior.

```
You can filter both classes together with:
package:mine tag~:Main(Activity|ViewModel)
Here, tag~: uses a regular expression to match either tag.
```