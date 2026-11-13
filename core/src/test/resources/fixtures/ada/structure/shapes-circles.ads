with Ada.Text_IO; use Ada.Text_IO;
with Lists;
package Shapes.Circles is
   type Shape is abstract tagged record
      Name : String (1 .. 10);
   end record;
   function Area (S : Shape) return Float is abstract;
   procedure Draw (S : in out Shape'Class; Times : Natural := 1);
   type Circle is new Shape with record
      Radius : Float;
   end record;
   overriding function Area (C : Circle) return Float;
   package Int_Lists is new Lists (Element => Integer);
   procedure Old_Draw (S : in out Shape'Class) renames Draw;
   task type Worker is
      entry Start (N : Integer);
   end Worker;
   protected type Lock is
      procedure Take;
   private
      Busy : Boolean := False;
   end Lock;
private
   Count : Natural := 0;
end Shapes.Circles;
