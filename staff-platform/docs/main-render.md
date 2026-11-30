
## engineering goals: 
- maintainability, 
- testability, 
- reliability, and 
- observability, 

not just making the screen work.

## findViewById() 
searches the existing Java View objects in memory, NOT the XML file.


## One small terminology refinement: it searches the View hierarchy, not the rendered pixels.

```agsl
activity_main.xml
       |
       | setContentView()
       v
JAVA OBJECTS IN MEMORY
       |
       +-- ConstraintLayout object
              id = main
              |
              +-- TextView object
                     id = welcomeText
                     text = "Welcome to Staff Platform"
       |
       | findViewById(R.id.welcomeText)
       v
Returns reference to existing TextView object
       |
       | welcomeText.setText("Initialized")
       v
Changes the object's state
       |
       v
Android updates the visible screen
```